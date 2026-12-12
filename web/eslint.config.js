import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import js from "@eslint/js";
import eslintReact from "@eslint-react/eslint-plugin";
import jsxA11y from "eslint-plugin-jsx-a11y";
import reactHooks from "eslint-plugin-react-hooks";
import reactRefresh from "eslint-plugin-react-refresh";
import tseslint from "typescript-eslint";

/** Fields whose name says that they hold a secret, which /proto must mark with debug_redact. */
const secretName = /(^|_)(password|token|secret|code|recovery_key|recovery_link)$/;

/**
 * The methods of the API whose request or answer holds a secret: a field that /proto marks with
 * `debug_redact = true`, also in a message that it holds. A field whose name says it holds a
 * secret must be marked, so that no method is left out. Their mutations go through
 * useSecretMutation (src/lib/secret-mutation.ts), which keeps no secret in TanStack Query's state.
 */
function secretMethods() {
  const directory = join(import.meta.dirname, "../proto/gamma/web/v1");
  const messages = new Map();
  const methods = [];
  for (const file of readdirSync(directory).filter((name) => name.endsWith(".proto"))) {
    const text = readFileSync(join(directory, file), "utf8")
      .replace(/\/\/.*$/gm, "")
      .replace(/\{\}/g, "{\n}");
    for (const [, message, body] of text.matchAll(/^message (\w+) \{([\s\S]*?)^\}/gm)) {
      const fields = [
        ...body.matchAll(/^\s+(?:optional |repeated )?([\w.]+) (\w+) = \d+([^;]*);/gm),
      ].map(([, type, name, options]) => {
        const secret = /debug_redact\s*=\s*true/.test(options);
        if (type === "string" && secretName.test(name) && !secret) {
          throw new Error(
            `${file}: ${message}.${name} looks like a secret. Mark it [debug_redact = true], or name it for what it holds.`,
          );
        }
        return { type, secret };
      });
      messages.set(message, fields);
    }
    for (const [, method, request, response] of text.matchAll(
      /rpc (\w+)\((\w+)\) returns \((\w+)\)/g,
    )) {
      methods.push({ method, request, response });
    }
  }
  const holdsSecret = (message, seen = new Set()) => {
    if (seen.has(message)) return false;
    seen.add(message);
    return (messages.get(message) ?? []).some(
      (field) => field.secret || holdsSecret(field.type, seen),
    );
  };
  return methods
    .filter(({ request, response }) => holdsSecret(request) || holdsSecret(response))
    .map(({ method }) => method[0].toLowerCase() + method.slice(1));
}

/**
 * The methods of the API whose request or answer holds a secret, but the session's: its answer
 * holds the CSRF token of the page, which lib/session.ts keeps for every call.
 */
const secrets = secretMethods().filter((method) => method !== "getSession");
if (secrets.length === secretMethods().length || secrets.length === 0) {
  throw new Error("The protos no longer mark the session's CSRF token, or nothing at all.");
}

/**
 * Where a method that holds a secret may be named: as the argument at `argument` of these, which
 * keep none of it in TanStack Query's state, nor TanStack Router's. Each is declared in `file`
 * only, and imported from `module` only, so that no other function can go by its name.
 */
const secretHelpers = {
  useSecretMutation: {
    argument: 0,
    file: "src/lib/secret-mutation.ts",
    module: "@/lib/secret-mutation",
  },
  useChange: {
    argument: 0,
    file: "src/components/security/data.ts",
    module: "@/components/security/data",
  },
  useSecretStep: {
    argument: 0,
    file: "src/components/security/data.ts",
    module: "@/components/security/data",
  },
  loadSecretStep: {
    argument: 2,
    file: "src/components/security/data.ts",
    module: "@/components/security/data",
  },
  secretRoute: {
    argument: undefined,
    file: "src/lib/secret-route.ts",
    module: "@/lib/secret-route",
  },
};

/** The helpers of `@tanstack/react-query` and `@connectrpc/connect-query` that lint knows by name. */
const queryHelpers = [
  "useMutation",
  "useQuery",
  "useSuspenseQuery",
  "useInfiniteQuery",
  "useSuspenseInfiniteQuery",
  "useQueries",
  "useSuspenseQueries",
  "usePrefetchQuery",
  "usePrefetchInfiniteQuery",
  "queryOptions",
  "infiniteQueryOptions",
  "mutationOptions",
  "createQueryOptions",
  "createInfiniteQueryOptions",
  "callUnaryMethod",
];
const queryPackages = "/^@(tanstack\\/react-query|connectrpc\\/connect-query)$/";

/**
 * A method of the API named as `Service.method.name`, for `names`: the only way to name one, as
 * computed access to a service or its methods is refused (see below).
 */
function methodNamed(names) {
  const pattern = `/^(${names.join("|")})$/`;
  return [`MemberExpression[object.property.name='method'][property.name=${pattern}]`];
}

/** The loader and beforeLoad of a route that spreads secretRoute (see lib/secret-route.ts). */
const secretRouteLoader =
  "CallExpression[callee.callee.name='createFileRoute'] > ObjectExpression:has(> SpreadElement[argument.name='secretRoute']) > Property[key.name=/^(loader|beforeLoad)$/]";

/** Where a method that holds a secret is named outside the argument of a secret helper. */
function secretNamedOutsideHelpers(names) {
  const allowed = Object.entries(secretHelpers)
    .filter(([, { argument }]) => argument !== undefined)
    .map(
      ([name, { argument }]) =>
        `CallExpression[callee.name='${name}'] > MemberExpression:nth-child(${argument + 1})`,
    );
  return methodNamed(names).map(
    (named) => `${named}${allowed.map((place) => `:not(${place})`).join("")}`,
  );
}

/**
 * Code that only one place may hold, as `no-restricted-syntax` selectors: the place that owns it
 * gets every other selector but its own (see the overrides below), so no rule is turned off.
 */
const restricted = {
  everywhere: [
    // TanStack Query runs the callbacks given to mutate or mutateAsync for one call only while
    // the component that made it is shown, so a failure told by them is lost once the user
    // leaves the page. Tell it from useMutation's options or the awaited call instead.
    {
      selector: "CallExpression[callee.property.name=/^mutate(Async)?$/][arguments.length>1]",
      message:
        "Callbacks given to mutate or mutateAsync run only while the component is shown. Use useMutation's options or await the call.",
    },
    // A form that catches the failure of its save and shows its field errors itself shows them
    // on nothing once the user has left the page, and the failure is lost.
    {
      selector: "CatchClause CallExpression[callee.name='fieldErrors']",
      message:
        "Field errors shown from a catch are lost once the form is gone. Show them from the mutation's error, with a FailureMeta that says so (see lib/failures.ts).",
    },
    // Every failure has one owner (see lib/failures.ts): a mutation's own onError would tell it a
    // second time, or tell it while the form shows it.
    {
      selector: "CallExpression[callee.name='useMutation'] Property[key.name='onError']",
      message:
        "The MutationCache tells a mutation's failure, or leaves it to the component that shows it. Say which in the mutation's meta (see lib/failures.ts).",
    },
    // TanStack Query keeps a mutation's request and answer for minutes, also once it failed, and
    // a query's answer while anything shows it and for minutes after. So a method that holds a
    // secret is only named as the argument of a helper that keeps none of it: useSecretMutation
    // for a change, loadSecretStep and useSecretStep for a page that shows one.
    ...secretNamedOutsideHelpers(secrets).map((selector) => ({
      selector,
      message:
        "The request or answer of this method holds a secret, which TanStack Query would keep. Name it only in useSecretMutation (or useChange), or loadSecretStep and useSecretStep (see lib/secret-mutation.ts).",
    })),
    // So that lint sees every method that is named: never a service's methods as a whole.
    {
      selector:
        "MemberExpression[property.name=/^methods?$/][object.name=/Service$/]:not(MemberExpression > MemberExpression.object)",
      message:
        "Name a method of the API as Service.method.name, so that lint can tell whether it holds a secret.",
    },
    {
      selector: "VariableDeclarator[init.name=/Service$/] > ObjectPattern",
      message:
        "Name a method of the API as Service.method.name, so that lint can tell whether it holds a secret.",
    },
    // Nor by computed access, such as Service["method"].name or Service.method[name], which lint
    // can't read the name of.
    {
      selector: [
        "MemberExpression[computed=true][object.name=/Service$/]",
        "MemberExpression[computed=true][object.property.name=/^methods?$/]",
        "MemberExpression[computed=true][property.value=/^methods?$/]",
        "MemberExpression[computed=true][property.quasis.0.value.cooked=/^methods?$/]",
      ].join(", "),
      message:
        "Name a method of the API as Service.method.name, so that lint can tell whether it holds a secret.",
    },
    // TanStack Router keeps what a page's loader returned for minutes after the page is left, and
    // what a preload loaded. A loader that loads a secret is on a route with secretRoute, which is
    // never preloaded (see lib/secret-route.ts).
    ...methodNamed(secrets).map((named) => ({
      selector: `CallExpression[callee.name='loadSecretStep'] > ${named}:not(${secretRouteLoader.replace("/^(loader|beforeLoad)$/", "'loader'")} ${named})`,
      message:
        "This loads a secret, which TanStack Router keeps once the page is left. Load it in the loader of a route that spreads secretRoute (see lib/secret-route.ts).",
    })),
    // And the router keeps what the loader of the page shown returned, and what its beforeLoad
    // returned, as long as the document lives, also once it is left (see lib/document-left.ts). So
    // they return nothing: the loader only loads the secret into TanStack Query, which forgets it,
    // and the page reads it from there with useSecretStep, and what its url holds from the url.
    {
      selector: [
        `${secretRouteLoader} ReturnStatement[argument]`,
        `${secretRouteLoader} ArrowFunctionExpression[expression=true]`,
        `${secretRouteLoader}:not([value.type='FunctionExpression']):not([value.type='ArrowFunctionExpression'])`,
      ].join(", "),
      message:
        "The router keeps what the loader of a page returns. A route that spreads secretRoute returns nothing from its loader: the page reads the secret with useSecretStep, and what its url holds from the url (see lib/secret-route.ts).",
    },
    // The rules here know the helpers of these packages by name: never by another one.
    {
      selector: `ImportDeclaration[source.value=${queryPackages}] > :matches(ImportNamespaceSpecifier, ImportDefaultSpecifier)`,
      message:
        "Import the helpers of TanStack Query and Connect Query by name, which lint checks their use by.",
    },
    ...queryHelpers.map((name) => ({
      selector: `ImportDeclaration[source.value=${queryPackages}] > ImportSpecifier[imported.name='${name}']:not([local.name='${name}'])`,
      message:
        "Import the helpers of TanStack Query and Connect Query by their own name, which lint checks their use by.",
    })),
    {
      selector: `:matches(ExportNamedDeclaration, ExportAllDeclaration, ImportExpression)[source.value=${queryPackages}]`,
      message:
        "Import the helpers of TanStack Query and Connect Query by their own name, which lint checks their use by.",
    },
    ...Object.entries(secretHelpers).map(([name, { module }]) => ({
      selector: `ImportDeclaration:not([source.value='${module}']) > ImportSpecifier[local.name='${name}']`,
      message: `Import ${name} from ${module}, which lint knows it by.`,
    })),
    {
      selector: `ImportDeclaration > ImportSpecifier[imported.name=/^(${Object.keys(secretHelpers).join("|")})$/]:not([local.name=/^(${Object.keys(secretHelpers).join("|")})$/])`,
      message: "Import the secret helpers by their own name, which lint knows them by.",
    },
    {
      selector:
        "CallExpression[callee.name='useMutation']:not([arguments.0.type=/^(MemberExpression|ObjectExpression)$/])",
      message:
        "Name the method (Service.method.x), so that lint can tell whether it holds a secret, or use useSecretMutation.",
    },
    // An action has one busy lifecycle, its scope's (see lib/busy.ts): from the click until what
    // follows the call, loading again or leaving the page, is done, the scope is disabled. A call
    // made with mutate, or whose isPending disables a button, ends before that, and alone.
    {
      selector: "CallExpression[callee.property.name='mutate']",
      message:
        "Run the call as an action of its busy scope: mutateAsync in useBusyScope's run, or in an RpcForm's onSave (see lib/busy.ts).",
    },
    {
      selector: "MemberExpression[property.name='isPending']",
      message:
        "A mutation's isPending ends before what follows the call is done. Its busy scope disables the controls (see lib/busy.ts); for a query, read its status.",
    },
    {
      selector:
        "JSXAttribute[name.name=/^on(?!Save$)[A-Z]/] CallExpression[callee.property.name='mutateAsync']",
      message:
        "Run the call as an action of its busy scope: in useBusyScope's run, or in an RpcForm's onSave (see lib/busy.ts).",
    },
    // An action leads the user elsewhere only while they are still where it started, and settles
    // also when the page keeps them (see leadTo in lib/busy.ts): a late answer never overrides a
    // navigation that the user started, and the router never settles a navigation it blocked.
    {
      selector:
        "AwaitExpression > CallExpression:matches([callee.name='navigate'], [callee.property.name='navigate'])",
      message:
        "Lead the user elsewhere after an action with its leadTo (see ActionContext in lib/busy.ts), which only does so while they are where it started.",
    },
    {
      selector:
        "ArrowFunctionExpression > CallExpression:matches([callee.name='navigate'], [callee.property.name='navigate']):not(CallExpression:matches([callee.name=/^(leadTo|openWithCredentials)$/], [callee.property.name='leadTo']) > ArrowFunctionExpression > CallExpression)",
      message:
        "Lead the user elsewhere after an action with its leadTo (see ActionContext in lib/busy.ts), which only does so while they are where it started.",
    },
    // A submit button outside its form isn't disabled with the form while it saves.
    {
      selector: "JSXOpeningElement[name.name=/^(Button|button)$/] > JSXAttribute[name.name='form']",
      message:
        "Put the button inside its RpcForm, which disables it while the form saves, instead of pointing to the form.",
    },
    {
      selector:
        "CallExpression[callee.name='confirm'], CallExpression[callee.object.name='window'][callee.property.name='confirm']",
      message: "Use ConfirmButton with the affected name and consequences in the dialog.",
    },
  ],
  owned: {
    privateFields: [
      {
        selector:
          "JSXOpeningElement[name.name=/^(Input|input)$/] > JSXAttribute[name.name='type'][value.value=/^(email|password)$/]",
        message:
          "Use EmailInput or PasswordInput from private-fields so the value is only revealed temporarily.",
      },
      {
        selector:
          ":matches(JSXElement, JSXFragment) > JSXExpressionContainer > :matches(MemberExpression[property.name=/^(email|emailAddress|newEmail|oldEmail)$/], Identifier[name=/^(email|emailAddress|newEmail|oldEmail)$/])",
        message: "Use PrivateEmail to display an address on screen.",
      },
    ],
    /** lib/failures.ts tells failures. */
    failures: [
      {
        selector:
          "CallExpression[callee.object.name='toast'][callee.property.name='error']:not([arguments.0.type=/^(Literal|TemplateLiteral)$/])",
        message:
          "Tell a failure with tellFailure (see lib/failures.ts), which tells it once, or leaves it to the MutationCache.",
      },
      {
        selector:
          "CallExpression[callee.object.name='toast'][callee.property.name='error'] CallExpression[callee.name=/^(errorMessage|failureMessage)$/]",
        message:
          "Tell a failure with tellFailure (see lib/failures.ts), which tells it once, or leaves it to the MutationCache.",
      },
    ],
    /** lib/query.ts writes the cache, only over older data (see showSaved). */
    query: [
      {
        selector: "CallExpression[callee.property.name=/^set(Query|Queries)Data$/]",
        message:
          "Show what Gamma answered with showSaved, or a change not yet saved with showUnsavedChange (see lib/query.ts): they never write over newer data.",
      },
    ],
    /** lib/secret-mutation.ts makes the mutations that TanStack Query gets no request of. */
    secrets: [
      {
        selector:
          "ImportDeclaration[source.value='@tanstack/react-query'] > ImportSpecifier[imported.name='useMutation']",
        message:
          "Use useMutation of @connectrpc/connect-query, or useSecretMutation for a method that holds a secret (see lib/secret-mutation.ts).",
      },
    ],
    /** lib/session.ts keeps the session, whose answer holds the CSRF token (see above). */
    session: methodNamed(["getSession"]).map((selector) => ({
      selector,
      message:
        "The session's answer holds the CSRF token: only lib/session.ts loads it. Use useSession or what else it gives.",
    })),
    /** lib/navigation.ts keeps the user on the page, and settles navigations that it stops. */
    navigation: [
      {
        selector: "CallExpression[callee.name='useBlocker']",
        message:
          "Keep the user on the page with useBlockWhile (lib/navigation.ts), which settles the navigations it stops.",
      },
    ],
    ...Object.fromEntries(
      Object.entries(secretHelpers).map(([name, { file }]) => [
        `declares ${name}`,
        [
          {
            selector: `:matches(FunctionDeclaration, VariableDeclarator)[id.name='${name}']`,
            message: `Only ${file} declares ${name}, which lint trusts with secrets.`,
          },
        ],
      ]),
    ),
    /** lib/forms.tsx and lib/rpc-form.tsx hold the forms. */
    forms: [
      {
        selector: "JSXOpeningElement[name.name='form']",
        message:
          "Use RpcForm for a form that saves through Gamma's API, which is disabled while it saves; NativeForm for one that the browser posts; or SearchForm.",
      },
    ],
  },
};

/** The selectors for the file that owns the code of `owners` (checked by eslint.test.js). */
export function restrictedBut(...owners) {
  return [
    "error",
    ...restricted.everywhere,
    ...Object.entries(restricted.owned)
      .filter(([name]) => !owners.includes(name))
      .flatMap(([, selectors]) => selectors),
  ];
}

// As strict as the tools go: every type-checked rule of typescript-eslint, React's rules (including
// those of the React Compiler), and the strict accessibility rules.
export default tseslint.config(
  { ignores: ["dist", "src/gen", "src/routeTree.gen.ts"] },
  js.configs.recommended,
  tseslint.configs.strictTypeChecked,
  tseslint.configs.stylisticTypeChecked,
  {
    languageOptions: {
      parserOptions: {
        projectService: true,
        tsconfigRootDir: import.meta.dirname,
      },
    },
  },
  {
    files: ["src/**/*.{ts,tsx}"],
    extends: [
      eslintReact.configs["strict-type-checked"],
      reactHooks.configs.flat["recommended-latest"],
      jsxA11y.flatConfigs.strict,
      reactRefresh.configs.vite,
    ],
  },
  {
    rules: {
      "@typescript-eslint/no-unused-vars": [
        "error",
        { argsIgnorePattern: "^_", varsIgnorePattern: "^_", destructuredArrayIgnorePattern: "^_" },
      ],
      // Numbers and booleans read fine in messages.
      "@typescript-eslint/restrict-template-expressions": [
        "error",
        { allowNumber: true, allowBoolean: true },
      ],
      // TanStack Router redirects and answers "not found" by throwing what redirect() and
      // notFound() return, which aren't Errors.
      "@typescript-eslint/only-throw-error": [
        "error",
        {
          allow: [
            {
              from: "package",
              package: "@tanstack/router-core",
              name: ["Redirect", "NotFoundError"],
            },
          ],
        },
      ],
      "no-restricted-syntax": restrictedBut(),
      eqeqeq: "error",
      "no-console": "error",
      "prefer-const": "error",
      "object-shorthand": "error",
    },
  },
  {
    // TanStack Router's route files export their Route, and shadcn's components export their
    // variants next to them; both keep state on reload during development.
    files: ["src/routes/**/*.tsx", "src/components/ui/**/*.tsx"],
    rules: { "react-refresh/only-export-components": "off" },
  },
  {
    files: ["src/components/private-fields.tsx"],
    rules: { "no-restricted-syntax": restrictedBut("privateFields") },
  },
  { files: ["src/lib/failures.ts"], rules: { "no-restricted-syntax": restrictedBut("failures") } },
  { files: ["src/lib/query.ts"], rules: { "no-restricted-syntax": restrictedBut("query") } },
  {
    files: ["src/lib/secret-mutation.ts"],
    rules: { "no-restricted-syntax": restrictedBut("secrets", "declares useSecretMutation") },
  },
  {
    files: ["src/components/security/data.ts"],
    rules: {
      "no-restricted-syntax": restrictedBut(
        "declares useChange",
        "declares useSecretStep",
        "declares loadSecretStep",
      ),
    },
  },
  {
    files: ["src/lib/secret-route.ts"],
    rules: { "no-restricted-syntax": restrictedBut("declares secretRoute") },
  },
  {
    files: ["src/lib/forms.tsx", "src/lib/rpc-form.tsx"],
    rules: { "no-restricted-syntax": restrictedBut("forms") },
  },
  { files: ["src/lib/session.ts"], rules: { "no-restricted-syntax": restrictedBut("session") } },
  {
    files: ["src/lib/navigation.ts"],
    rules: { "no-restricted-syntax": restrictedBut("navigation") },
  },
  {
    files: ["vite.config.ts", "eslint.config.js", "eslint.test.js"],
    ...tseslint.configs.disableTypeChecked,
  },
);
