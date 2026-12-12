import { readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import js from "@eslint/js";
import eslintReact from "@eslint-react/eslint-plugin";
import jsxA11y from "eslint-plugin-jsx-a11y";
import reactHooks from "eslint-plugin-react-hooks";
import reactRefresh from "eslint-plugin-react-refresh";
import tseslint from "typescript-eslint";

const secretName = /(^|_)(password|token|secret|code|recovery_key|recovery_link)$/;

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

const secrets = secretMethods().filter((method) => method !== "getSession");
if (secrets.length === secretMethods().length || secrets.length === 0) {
  throw new Error("The protos no longer mark the session's CSRF token, or nothing at all.");
}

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

function methodNamed(names) {
  const pattern = `/^(${names.join("|")})$/`;
  return [`MemberExpression[object.property.name='method'][property.name=${pattern}]`];
}

const secretRouteLoader =
  "CallExpression[callee.callee.name='createFileRoute'] > ObjectExpression:has(> SpreadElement[argument.name='secretRoute']) > Property[key.name=/^(loader|beforeLoad)$/]";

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

function exposedValue(names) {
  const pattern = `/^(${names.join("|")})$/`;
  const value = `:matches(MemberExpression[property.name=${pattern}], Identifier[name=${pattern}])`;
  return [
    ":matches(JSXElement, JSXFragment)",
    "JSXAttribute[name.name=/^(aria-label|aria-description|title|alt)$/]",
    "JSXOpeningElement[name.name=/^(CopyableId|CopyButton)$/] > JSXAttribute[name.name='value']",
  ]
    .flatMap((parent) => [
      `${parent} > JSXExpressionContainer > ${value}`,
      `${parent} > JSXExpressionContainer > TemplateLiteral > ${value}`,
    ])
    .join(", ");
}

const restricted = {
  everywhere: [
    {
      selector: "CallExpression[callee.property.name=/^mutate(Async)?$/][arguments.length>1]",
      message:
        "Callbacks given to mutate or mutateAsync run only while the component is shown. Use useMutation's options or await the call.",
    },
    {
      selector: "CatchClause CallExpression[callee.name='fieldErrors']",
      message:
        "Field errors shown from a catch are lost once the form is gone. Show them from the mutation's error, with a FailureMeta that says so (see lib/failures.ts).",
    },
    {
      selector: "CallExpression[callee.name='useMutation'] Property[key.name='onError']",
      message:
        "The MutationCache tells a mutation's failure, or leaves it to the component that shows it. Say which in the mutation's meta (see lib/failures.ts).",
    },
    ...secretNamedOutsideHelpers(secrets).map((selector) => ({
      selector,
      message:
        "The request or answer of this method holds a secret, which TanStack Query would keep. Name it only in useSecretMutation (or useChange), or loadSecretStep and useSecretStep (see lib/secret-mutation.ts).",
    })),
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
    ...methodNamed(secrets).map((named) => ({
      selector: `CallExpression[callee.name='loadSecretStep'] > ${named}:not(${secretRouteLoader.replace("/^(loader|beforeLoad)$/", "'loader'")} ${named})`,
      message:
        "This loads a secret, which TanStack Router keeps once the page is left. Load it in the loader of a route that spreads secretRoute (see lib/secret-route.ts).",
    })),
    {
      selector: [
        `${secretRouteLoader} ReturnStatement[argument]`,
        `${secretRouteLoader} ArrowFunctionExpression[expression=true]`,
        `${secretRouteLoader}:not([value.type='FunctionExpression']):not([value.type='ArrowFunctionExpression'])`,
      ].join(", "),
      message:
        "The router keeps what the loader of a page returns. A route that spreads secretRoute returns nothing from its loader: the page reads the secret with useSecretStep, and what its url holds from the url (see lib/secret-route.ts).",
    },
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
          "JSXOpeningElement[name.name=/^(Input|input|Textarea|textarea)$/] > JSXAttribute[name.name='name'][value.value=/^(code|recoveryKey)$/]",
        message: "Use OneTimeCodeInput or RecoveryKeyInput for a sign-in code or key.",
      },
      {
        selector: exposedValue([
          "secret",
          "clientSecret",
          "token",
          "recoveryKey",
          "recoveryLink",
          "apiKeyToken",
          "password",
        ]),
        message: "Use PrivateCode to display a credential.",
      },
      {
        selector: "JSXOpeningElement[name.name='QrCode']",
        message: "Use AuthenticatorQrCode to hide setup codes until requested.",
      },
      {
        selector:
          "JSXOpeningElement[name.name=/^(Input|input)$/] > JSXAttribute[name.name='type'][value.value=/^(email|password)$/]",
        message:
          "Use EmailInput or PasswordInput from private-fields so the value is only revealed temporarily.",
      },
      {
        selector: exposedValue(["email", "emailAddress", "ownerEmail", "newEmail", "oldEmail"]),
        message: "Use PrivateEmail to display an address on screen.",
      },
    ],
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
    query: [
      {
        selector: "CallExpression[callee.property.name=/^set(Query|Queries)Data$/]",
        message:
          "Show what Gamma answered with showSaved, or a change not yet saved with showUnsavedChange (see lib/query.ts): they never write over newer data.",
      },
    ],
    secrets: [
      {
        selector:
          "ImportDeclaration[source.value='@tanstack/react-query'] > ImportSpecifier[imported.name='useMutation']",
        message:
          "Use useMutation of @connectrpc/connect-query, or useSecretMutation for a method that holds a secret (see lib/secret-mutation.ts).",
      },
    ],
    session: methodNamed(["getSession"]).map((selector) => ({
      selector,
      message:
        "The session's answer holds the CSRF token: only lib/session.ts loads it. Use useSession or what else it gives.",
    })),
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
    forms: [
      {
        selector: "JSXOpeningElement[name.name='form']",
        message:
          "Use RpcForm for a form that saves through Gamma's API, which is disabled while it saves; NativeForm for one that the browser posts; or SearchForm.",
      },
    ],
  },
};

export function restrictedBut(...owners) {
  return [
    "error",
    ...restricted.everywhere,
    ...Object.entries(restricted.owned)
      .filter(([name]) => !owners.includes(name))
      .flatMap(([, selectors]) => selectors),
  ];
}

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
      "@typescript-eslint/restrict-template-expressions": [
        "error",
        { allowNumber: true, allowBoolean: true },
      ],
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
    files: ["vite.config.ts", "eslint.config.js", "eslint.test.js", "source-lint*.js"],
    ...tseslint.configs.disableTypeChecked,
  },
);
