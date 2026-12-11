/**
 * The options of a page whose loader loads a secret, such as a reset token, a registration link or
 * the key of an authenticator app: `createFileRoute(path)({ ...secretRoute, loader, ... })`.
 *
 * TanStack Router keeps what the loader of a page returned (its `loaderData`): for the page shown,
 * as long as the document lives, which clearing its cache doesn't change; for a page that was left,
 * for its `gcTime`, five minutes unless set; and what a preload loaded for its `preloadGcTime`. So
 * the loader of such a page returns nothing: it only loads the secret into TanStack Query with
 * loadSecretStep, and the page reads it from there with useSecretStep, which forgets it once the
 * page is left, and so does tearing the app down as the document is left (see
 * lib/document-left.ts). A secret of the url, such as the token of a mailed link, the page reads
 * from the url. Such a page is never preloaded, and the router forgets it as soon as another page is
 * shown.
 *
 * Lint holds every route whose loader loads a method whose request or answer holds a secret to
 * this, and the loader and beforeLoad of such a route to return nothing (see eslint.config.js).
 */
export const secretRoute = { preload: false, gcTime: 0, preloadGcTime: 0 } as const;
