# Gamma web interface

React 19 (with the React Compiler), TanStack Router and Query, Tailwind CSS 4 and shadcn/ui,
talking to Gamma with protobuf messages over the [Connect](https://connectrpc.com) protocol.

```
proto/gamma/web/v1/*.proto   The API: messages and services, shared by Gamma and the web interface
web/src/gen/                 Generated JavaScript and types (pnpm generate, not committed)
app/build/generated/...      Generated Java messages and a <Service>Rpc interface per service
web/src/routes/              One file per page (TanStack Router file routes)
web/src/components/ui/       shadcn/ui components, restyled to Gamma's look
web/src/components/          Gamma's shared components (app shell, pickers, sign-in card, ...)
web/src/lib/                 Transport, session, forms, passkeys, toasts
```

## Developing

Run Gamma (see the main README) with `BASE_URL=http://localhost:5173`, then:

```bash
cd web
pnpm install
pnpm dev          # http://localhost:5173, calls Gamma at http://localhost:8081 (GAMMA_URL)
```

Gamma only answers calls from pages on its own `BASE_URL`, and passkeys only work there, so it
must be the address you open in the browser.

Page loads go to Gamma like in production, so its security filter chain and page controllers run
for them: signing in, the email code and `/oauth2/authorize` work as they do in the jar. When Gamma
answers with its page of the web interface, which it marks with the header `X-Gamma-Shell: page`,
`pnpm dev` sends Vite's `index.html` with hot reloading in its place, keeping Gamma's status and
error. Any other answer comes back as it is. Everything else but the frontend's own files (`/src`,
`/assets`, `/img`, `/fonts` and Vite's `/@…`) goes to Gamma as it is. Only paths go to Gamma, at
`GAMMA_URL`: a request for anything else, such as `//example.com/`, is refused.

`pnpm generate` runs the route generator's ES module build. Its `tsr` command loads the CommonJS
build of the router, which warns about a circular import.

`./gradlew build` builds the web interface into the jar. Skip it with `-PskipWeb` when only working
on the backend.

```bash
pnpm typecheck && pnpm lint && pnpm format:check
```

## Designing for occasional visitors

Home, People and Groups are visible without opening a menu, including on a phone. Keep their labels, icons and search terms together in `components/navigation.ts`. Search works by name, nickname or CID, and People can also be narrowed to a current group. The browser back button and the directory links on profiles and yearbooks preserve filters. Recent choices belong to one signed-in user and can be cleared from search.

Use `PersonAvatar` and `GroupCover` with the version returned by the API. Reserve the frame before loading. Default pictures use a local fallback. When a photo changes, only its versioned URL changes.

Use `PrivateEmail`, `EmailInput` and `PasswordInput` from `components/private-fields.tsx` for addresses and passwords. Reveals last at most 15 seconds and end on blur or when the tab is hidden. These controls help on shared screens. The server still has to authorize the request and exclude private fields from public responses. Use `ConfirmButton` for an irreversible action and name the affected record and consequences. The lint tests cover these conventions.

## How a page works

1. **The url decides who may open it.** Every page load is answered with the same `index.html`
   by `SpaController`, after the web security filter chain has checked the url, exactly like
   before: `/me/security` needs a recent sign-in, `/register` must not be signed in, and so on.
   Pages that must check or do something on the server before showing, such as the email code
   step that mails a code, have a small page controller that returns `SpaShell.page()`.
2. **The route loads its data before rendering.** A route's `loader` calls
   `ensureQuery(context.queryClient, load, Service.method.x, input)` (`lib/query.ts`), where
   `load` is the rest of the loader's arguments, which tell Gamma whether the call is a preload
   and which page it is for. The component reads it with
   `useSuspenseQuery(Service.method.x, input)`. Links preload on hover, so pages open with their
   data and nothing jumps around while loading. Forms that save a whole list load with
   `fetchFreshQuery`, and a page whose request or answer holds a secret with `loadSecretStep` and
   `useSecretStep` (`components/security/data.ts`), which forget it once the page is left. Such a
   route spreads `secretRoute` (`lib/secret-route.ts`) into its options, and its loader returns
   nothing: the router keeps a page's `loaderData` for as long as the document lives, and for
   minutes after the page is left, and what a preload loaded. A secret of the url, such as the token
   of a mailed link, the page reads from the url (`useSearchParam`).
3. **Changes are calls.** `useMutation(Service.method.y)`, then show what was saved. Field errors
   come back as `FieldViolations` (see `fieldErrors()` in `lib/rpc.ts`); show them with
   `<Field error=...>`. Lint holds each of these rules:
   - Every action of a page step or a card shares one busy lifecycle (`lib/busy.ts`). A form that
     saves is an `<RpcForm onSave=...>` (`lib/rpc-form.tsx`) around all of the form, its footer
     and Cancel included; a button that does something on its own, such as Remove or Delete, is
     an `<ActionButton action=...>` or a `ConfirmButton`. Each runs as an
     action of the nearest `<BusyScope>` (a card, or a step of a page), and an RpcForm without one
     is a scope of its own. From the click until the whole action is done, loading again what it
     changed and leaving the page included, every control of the scope is disabled, so one action
     can't start while another is under way. A scope in another one is disabled while the outer one
     is busy, too. After a refused save, the focus goes to the first invalid field, or else back to
     the submit button.
   - An action awaits everything it starts, and only leads the user elsewhere with `leadTo` of its
     `ActionContext` (given to an ActionButton's action, an RpcForm's `onSave` and a
     `useSecretMutation`'s `onSuccess`): only while the user is still where it started, so never
     once they have clicked a link, even while that page is still loading, and it settles also when
     the page keeps the user (see below). So `mutateAsync`, never `mutate`, no `isPending`, and no
     `await navigate(...)`.
   - Every failure is told once, by one owner (`lib/failures.ts`): the MutationCache tells a
     mutation's failure, unless its `meta` says that the component on the page shows it, such as
     field errors from `mutation.error`. No `onError`, and no `toast.error` of a failure.
   - A save's answer is written to the cache only by `showSaved` (`lib/query.ts`), and only over
     older data: a change over its exact predecessor, a whole state over any older version.
     Anything else is loaded again. `showSaved` returns `loaded`, which the action awaits, and what
     the save made, which the form keeps with `useSavedChanges` and shows until the query catches
     up: ordered by version, so a late answer never hides a newer save, and merged when an answer
     holds only what it changed.
   - Secrets (passwords, codes, tokens, recovery keys and links, new client secrets and api key
     tokens) are never kept in TanStack Query's state. Their fields are marked
     `[debug_redact = true]` in the protos, and a method whose request or answer holds one is only
     named as the argument of a helper that keeps none of it: `useSecretMutation`
     (`lib/secret-mutation.ts`) for a change, and `loadSecretStep` and `useSecretStep` for a page,
     whose route spreads `secretRoute` and whose loader returns nothing. Lint reads the list of
     those methods from the protos, refuses them anywhere else, refuses a value returned by the
     loader of a `secretRoute`, and refuses an unmarked field whose name says it is a secret. A
     secret that is shown once, such as a new api key token, goes to the page that shows it
     through `useOneTimeCredentials`, in memory only. Should that page fail to load in a way that
     loading it again can help, its error offers to, and shows it then; else it is forgotten, and
     the user told, but for a sign-in step. `openWithCredentials` decides this from the error,
     whichever component the page shows it with. While a call that makes one is under way,
     `useKeepOnPage` keeps the user on the page, so the new secret is never lost; not once Gamma
     has answered that call itself with a sign-in step, which it does before it makes anything.
   - Nothing of the app lives on in a document that the browser keeps in its back-forward cache:
     as the document is left (`pagehide`), the app has departed for good: every call under way is
     aborted, React's root is unmounted, TanStack Query's and Router's caches, the messages and
     what was handed over to be shown once are cleared, and whatever still runs keeps nothing
     (`hasDeparted`). A document that the browser shows again from the cache is loaded again
     (`lib/document-left.ts`). A message's action never holds a secret: it looks it up while it is
     kept.
4. **Sign-in steps are real pages.** Forms that post to Spring Security's endpoints (`/login`,
   `/logout`, `/login/totp`, ...) are `<NativeForm>`s that the browser posts and follows the
   redirect of. When a call needs a sign-in step, such as confirming the sign-in again, Gamma
   answers with a `Redirect` error detail, before it does anything; the transport then loads that
   page, and Gamma returns to the page the call was made from afterwards: the step's location
   carries a continuation, which only loading it follows. Only while the user is still where the
   call was made, though, in the same navigation (`lib/navigation.ts`), which going back to the
   page is not: a user who has gone elsewhere meanwhile stays there, and the call is over, did
   nothing, and is told to nobody. A call whose change ended the session, such as removing the
   password, says so (`session_ended`), and the user always goes to sign in again. A page that
   follows something done, such as signing in, is loaded with `loadNextPage`: should it not open,
   what was done stays done, and the user is told to reload.

## The API

- One `.proto` file per area, package `gamma.web.v1`, `java_multiple_files` and
  `java_package = "it.chalmers.gamma.rpc.v1"`. Each method has its own `<Method>Request` and
  `<Method>Response`. `buf lint` (`pnpm exec buf lint ../proto`) checks the style.
- A Spring bean implements the generated `<Service>Rpc` interface, in
  `adapter/primary/rpc/<area>/`. It translates between messages and the facades, which check
  access with `AccessGuard` like before.
- Who may call a method is decided by its url in `security/RpcAccessRules.java`: the same rule as
  the page the method belongs to. Calls that match no rule need a full sign-in.
- Errors: throw `RpcException` (`notFound`, `invalidField`, `FieldErrors.throwIfAny()`, ...). The
  dispatcher turns `AccessGuard.AccessDeniedException` into `permission_denied`,
  `StaleDomainObjectException` into `aborted` and a missing usable admin into
  `failed_precondition`. Messages are shown to the user.
- Calls are protected against CSRF by the session's token in the `X-CSRF-TOKEN` header, and by
  only accepting the Connect content types with `Connect-Protocol-Version: 1` from the same origin.

## Look and feel

Gamma's style: Inter for the interface and JetBrains Mono for the wordmark and anything code-like
(ids, cids, tokens; the `mono` class or `font-mono`), a soft green-grey page (`bg-background`),
white cards with a header band and a muted footer of actions (`Card`, `CardHeader`, `CardFooter`),
green primary buttons and white secondary ones. Colours are tokens in `src/styles.css`, in light
and dark, and so is the type scale: `text-title` (page titles), `text-heading` (section and card
titles), `text-body`, `text-meta` (hints, meta data) and `text-eyebrow` (table headers, small
capitals over groups).

Build pages from the layout primitives, so that every page lines up the same way:

| Component                                | For                                                                   |
| ---------------------------------------- | --------------------------------------------------------------------- |
| `Page` (`page.tsx`)                      | Header (title, description, actions), optional toolbar, content       |
| `Toolbar`, `SearchInput`, `SegmentedNav` | Search, filters and view tabs under the header (`toolbar.tsx`)        |
| `Section`, `SettingsSection`             | A titled part of a page; a settings row of label column and card      |
| `DataTable`, `rowLinkClass`              | Every table: on a card, 44px rows, the primary column a link          |
| `EmptyState`                             | Nothing to show, and the error pages (`error-pages.tsx`)              |
| `FormActions`, `FormFields`, `Field`     | Forms: label above the field, help and errors under it, actions right |

- A page is `width="full"` (lists, tables, overviews) or `width="narrow"` (forms, settings,
  details). Both start at the title's left edge; nothing is centred under a left aligned title.
- Controls are 40px high (buttons, inputs, selects); small buttons are too on touch screens.
- Nothing may move once a page is shown: give images their size, reserve space for things that
  appear, and never show a loading state in place of content that is already there.
- Keep the accessible names of the old pages (headings, labels, button names): the end to end
  tests find everything by role and name, and so do screen reader users.
- Use native `<select>` (`NativeSelect`) and form controls: they work best on phones.
