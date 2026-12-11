import type {
  DescMessage,
  DescMethodUnary,
  MessageInitShape,
  MessageShape,
} from "@bufbuild/protobuf";
import {
  Code,
  ConnectError,
  createContextKey,
  createContextValues,
  type ContextValues,
  type Interceptor,
} from "@connectrpc/connect";
import { createConnectTransport } from "@connectrpc/connect-web";
import type { AnyRouter } from "@tanstack/react-router";
import { FieldViolationsSchema, RedirectSchema } from "@/gen/gamma/web/v1/errors_pb";
import { SessionService } from "@/gen/gamma/web/v1/session_pb";
import { departureSignal } from "@/lib/document-left";
import { shownPage, toast } from "@/lib/toast";
import { currentNavigation, stillHere } from "@/lib/navigation";

/**
 * The CSRF token of the session. Gamma hands it out with the session (see session.ts), and every
 * call that changes something must send it.
 */
let csrfToken: string | undefined;

export function setCsrfToken(token: string) {
  csrfToken = token;
}

export function getCsrfToken(): string {
  return csrfToken ?? "";
}

export const CSRF_HEADER = "X-CSRF-TOKEN";
const PAGE_HEADER = "X-Gamma-Page";
export const CSRF_PARAMETER = "_csrf";

/**
 * The path of `location` on Gamma itself, with its query and fragment, or undefined when it leads
 * anywhere else. Resolved like the browser resolves a link, so that protocol relative urls
 * (`//host`) and backslashes, which browsers treat like slashes, never count as Gamma's. Control
 * characters (U+0000 to U+001F and U+007F to U+009F) are refused, the same ones as Gamma refuses
 * (PageRedirectsSupport.isSamePath), rather than left for the browser to drop or encode. So is a
 * path that resolves to one starting with `//`, such as `/.//host`: followed in turn, it would lead
 * to that host.
 */
export function samePath(location: string): string | undefined {
  for (const character of location) {
    const code = character.charCodeAt(0);
    if (code <= 0x1f || (code >= 0x7f && code <= 0x9f)) {
      return undefined;
    }
  }
  let url: URL;
  try {
    url = new URL(location, window.location.origin);
  } catch {
    return undefined;
  }
  if (
    url.origin !== window.location.origin ||
    url.pathname.startsWith("//") ||
    url.pathname.startsWith("/\\")
  ) {
    return undefined;
  }
  return url.pathname + url.search + url.hash;
}

/**
 * How long a document that is told to load another page has to leave before it is clear that it
 * stays, such as when the user stops it from loading, or stays when asked whether to leave (see
 * useKeepOnPage). A document that leaves is torn down as it goes (see lib/document-left.ts).
 */
const LEAVE_TIMEOUT = 10_000;

/**
 * Errors that settle a call or load that is over without telling the user anything: they went
 * elsewhere before Gamma answered, or stayed when Gamma's answer sent them to another page. Kept
 * by identity, like renewFailures below.
 */
const quietFailures = new WeakSet<ConnectError>();

/**
 * The quiet failures of calls that Gamma answered with a sign-in step once the user had gone
 * elsewhere (see gammaHeaders): Gamma had done nothing yet, and the step was not taken.
 */
const abandonedSteps = new WeakSet<ConnectError>();

function quietFailure(message: string): ConnectError {
  const error = new ConnectError(message, Code.Canceled);
  quietFailures.add(error);
  return error;
}

/**
 * The error of whatever was under way as the document was left: nobody is told, as the app is
 * gone from the page (see lib/document-left.ts).
 */
export function departedFailure(): ConnectError {
  return quietFailure("The page was left before Gamma answered.");
}

/**
 * Whether an error settles something that the user has moved on from, so nobody tells it: a call
 * whose answer sent the user to a sign-in step after they had gone elsewhere, or a page they were
 * sent to that never opened, as they stopped it or chose to stay.
 */
export function isQuietFailure(error: unknown): error is ConnectError {
  return error instanceof ConnectError && quietFailures.has(error);
}

/**
 * Whether an error is that of a call that needed a sign-in step, whose answer came once the user
 * had gone elsewhere (see gammaHeaders). Should the page shown fail with it all the same, such as
 * when its loader joined that call, still under way, for the same data, the page needs the step.
 */
export function isAbandonedSignInStep(error: unknown): error is ConnectError {
  return error instanceof ConnectError && abandonedSteps.has(error);
}

/**
 * Leaves the app for a page that Gamma serves, such as a sign-in step. Settles only should the
 * document stay all the same, such as when the user stops the page from loading: then as failed,
 * quietly, so that whatever waited for it, such as a busy scope, is done.
 */
export function loadPage(location: string): Promise<never> {
  window.location.assign(samePath(location) ?? "/");
  return new Promise<never>((_resolve, reject) => {
    // Never before the page is gone, as a rule, so nothing renders an error meanwhile.
    window.setTimeout(() => {
      reject(quietFailure("The page that Gamma sent you to did not open. Try again."));
    }, LEAVE_TIMEOUT);
  });
}

/**
 * Leaves for the page that follows something done, such as signing in, adding a passkey or a change
 * that ended the session, like loadPage. What was done stays done, whether the page opens or not:
 * should the document stay all the same, such as when the user stopped the page from loading, the
 * user is told that the page did not open, with Reload, and it never settles, so that whatever
 * waited for it stays done, and its form disabled, rather than tell a failure of what succeeded or
 * offer to do it again.
 */
export function loadNextPage(location: string): Promise<never> {
  return loadPage(location).catch(() => {
    toast.error("The page did not open. Reload the page.", { reload: shownPage() });
    return new Promise<never>(() => {
      // Done: only reloading goes on from here.
    });
  });
}

/** Where reloadForNewToken notes the page it loads again, for the page to find once loaded. */
const RELOAD_KEY = "gamma.reloaded-for-new-token";

/** The path and query of `location`, which say which page it is. */
function pageOf(location: string): string {
  const url = new URL(location, window.location.origin);
  return url.pathname + url.search;
}

/**
 * The page that this document was loaded for by reloadForNewToken, if it was, until Gamma accepts
 * a call with the new token. Until then, a call for the page that fails again doesn't load it
 * again, which would only repeat without end. Once the new token has worked, the session can still
 * end or change later, and the page may load itself again for that.
 */
let reloadedFor = takeReloadNote();

function takeReloadNote(): string | undefined {
  try {
    const page = sessionStorage.getItem(RELOAD_KEY) ?? undefined;
    sessionStorage.removeItem(RELOAD_KEY);
    return page === pageOf(window.location.href) ? page : undefined;
  } catch {
    return undefined;
  }
}

/**
 * The errors of pages that were loaded again for a new CSRF token, whose new token failed as
 * well. Kept by identity: ConnectError's instanceof matches any ConnectError, subclass or not.
 */
const renewFailures = new WeakSet<ConnectError>();

/** Whether the new CSRF token of a page failed as well (see reloadForNewToken). */
export function isRenewFailed(error: unknown): error is ConnectError {
  return error instanceof ConnectError && renewFailures.has(error);
}

/**
 * Loads a page again for a new CSRF token, when the session behind the token has ended or
 * changed. Only once for a page until its new token has worked: when the token that loading it gave
 * fails too, loading it again would only repeat that without end, so the user is told to reload
 * instead.
 */
export function reloadForNewToken(location: string): Promise<never> {
  const page = samePath(location) ?? "/";
  const failed = new ConnectError(
    "Gamma could not renew your session for this page. Reload the page to try again.",
    Code.Unauthenticated,
  );
  renewFailures.add(failed);
  if (reloadedFor === pageOf(page)) {
    throw failed;
  }
  try {
    sessionStorage.setItem(RELOAD_KEY, pageOf(page));
  } catch {
    // Without the note, a page that fails again would be loaded again without end.
    throw failed;
  }
  return loadPage(page);
}

/**
 * How a page's data is being loaded, as TanStack Router tells a route's loader: to open the page
 * at `location`, or only to preload it, when the pointer rests on a link to it.
 */
export interface Load {
  preload: boolean;
  location: {
    pathname: string;
    searchStr: string;
    href: string;
    state: { __TSR_key?: string | undefined };
  };
}

/** Set on the calls of a preload. */
const preloadKey = createContextKey(false, { description: "a call of a preload" });
/** The page that a call loads data for, when it isn't the page shown. */
const pageKey = createContextKey<string | undefined>(undefined, {
  description: "the page a call is for",
});
/** The navigation that a call loads a page for (see currentNavigation). */
const navigationKey = createContextKey<number | undefined>(undefined, {
  description: "the navigation a call loads a page for",
});
/** Told as a call's own answer sends the user to another page (see keptCall). */
const leavingKey = createContextKey<(() => void) | undefined>(undefined, {
  description: "told as the call leaves the page",
});

/**
 * The context of a call that keeps the user on the page while it runs (see useKeepOnPage):
 * `release` is told should Gamma answer it with another page to go to, such as a sign-in step,
 * before the document is left for it. Gamma answers so before it does anything, so nothing was
 * made that the page must wait for.
 */
export function keptCall(release: () => void): ContextValues {
  const contextValues = createContextValues();
  contextValues.set(leavingKey, release);
  return contextValues;
}

/**
 * The context of the calls that load a page's data. A preload's calls never leave for a sign-in
 * step, nor make Gamma remember a page to return to: only opening the page may. The calls of a
 * page that is being opened return to that page after a step, not to the page that is still
 * shown while it loads.
 */
export function loadContext(load: Load): ContextValues {
  const contextValues = createContextValues();
  if (load.preload) {
    contextValues.set(preloadKey, true);
  } else {
    contextValues.set(pageKey, load.location.pathname + load.location.searchStr);
    // The router runs the loaders of a navigation once it has started.
    contextValues.set(navigationKey, currentNavigation());
  }
  return contextValues;
}

/** Calls a method to load data for `load` (see loadContext). */
export async function callFor<I extends DescMessage, O extends DescMessage>(
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
  signal?: AbortSignal,
): Promise<MessageShape<O>> {
  const response = await transport.unary(
    method,
    signal,
    undefined,
    undefined,
    input,
    loadContext(load),
  );
  return response.message;
}

/** The page shown, which a change or a refetch of what it shows is made from. */
function currentPage(): string {
  return window.location.pathname + window.location.search;
}

/**
 * A page as the header that tells Gamma about it carries it: percent-encoded as UTF-8, like in a
 * URL, as a header only carries Latin-1 (setting one with more throws), and Gamma reads it as a
 * URI, which can't hold spaces, quotes and the like either. The router's paths are decoded, but
 * keep a percent sign that stands for itself encoded (%25), so encoding what is left gives the path
 * as the browser has it. Undefined for a page that can't be encoded, such as one with a lone
 * surrogate: Gamma then doesn't learn the page, and returns home after a sign-in step.
 */
function pageHeader(page: string): string | undefined {
  try {
    return page.replace(/[^\x21\x23-\x3b\x3d\x3f-\x5a\x5f\x61-\x7a\x7e]+/gu, (characters) =>
      encodeURIComponent(characters),
    );
  } catch {
    return undefined;
  }
}

/** The router, whose navigations the calls are bound to (see bindCallsTo). */
let callsRouter: AnyRouter | undefined;

/**
 * Binds every call to the navigation it is made in, so that its answer sends the user to a sign-in
 * step only while that navigation is still the user's (see gammaHeaders). The router's navigations
 * are counted with watchNavigations.
 */
export function bindCallsTo(router: AnyRouter): void {
  callsRouter = router;
}

/**
 * Whether the user is still where a call is made from now, once it is answered: for a call that
 * loads a page, while no navigation has started since the one that opens the page, which may still
 * be loading; for any other, while no navigation has started since the call was made, and the
 * router is loading no page (see stillHere), and only if it was as the call was made. A call made
 * while the user was already on their way elsewhere is from a page they are leaving. Going back to
 * the page is a navigation of its own: a call made on an earlier visit of it is over.
 */
function whereFrom(navigation: number | undefined): () => boolean {
  const router = callsRouter;
  if (router === undefined) {
    return () => true;
  }
  if (navigation !== undefined) {
    return () => currentNavigation() === navigation;
  }
  const here = stillHere(router);
  const hereAtStart = here();
  return () => hereAtStart && here();
}

const gammaHeaders: Interceptor = (next) => async (request) => {
  const preload = request.contextValues.get(preloadKey);
  // Gamma returns here after a sign-in step: the page being opened, or the page the call was made
  // from. A preload tells Gamma nothing, so that it never replaces the page to return to.
  const page = preload
    ? undefined
    : pageHeader(request.contextValues.get(pageKey) ?? currentPage());
  if (page !== undefined) {
    request.header.set(PAGE_HEADER, page);
  }
  if (csrfToken) {
    request.header.set(CSRF_HEADER, csrfToken);
  }
  const stillThere = preload ? undefined : whereFrom(request.contextValues.get(navigationKey));
  try {
    const response = await next(request);
    // Gamma checks the token of every call but the session's, which hands the token out.
    if (request.header.has(CSRF_HEADER) && request.service.typeName !== SessionService.typeName) {
      reloadedFor = undefined;
    }
    return response;
  } catch (error) {
    const connectError = ConnectError.from(error);
    const redirect = connectError.findDetails(RedirectSchema)[0];
    // A change that ended the session, such as removing the password, was made: the user goes to
    // sign in again, whatever they did meanwhile, as nothing of the app works any more.
    if (redirect?.sessionEnded) {
      request.contextValues.get(leavingKey)?.();
      return loadNextPage(redirect.location);
    }
    // Any other step is asked for before Gamma does anything. Only what the user did may leave the
    // page for it, and only while they are still where they did it: a user who went elsewhere
    // meanwhile stays there, and the call is over, and did nothing. A preload's error is left for
    // the page to load again, for real, when it is opened (see RouteError).
    if (redirect && stillThere !== undefined) {
      if (!stillThere()) {
        const abandoned = quietFailure(
          "You went elsewhere before Gamma answered, and it asked you to sign in first, so nothing was done.",
        );
        abandonedSteps.add(abandoned);
        throw abandoned;
      }
      // Its own keep no longer keeps the user, as nothing was made (see useKeepOnPage).
      request.contextValues.get(leavingKey)?.();
      return redirect.reload ? reloadForNewToken(redirect.location) : loadPage(redirect.location);
    }
    throw connectError;
  }
};

/**
 * The signal of a call: aborted by the caller, or as the document is left, which no call outlives
 * (see lib/document-left.ts).
 */
function callSignal(signal: AbortSignal | null | undefined): AbortSignal {
  return signal ? AbortSignal.any([signal, departureSignal]) : departureSignal;
}

export const transport = createConnectTransport({
  baseUrl: "/rpc",
  useBinaryFormat: true,
  interceptors: [gammaHeaders],
  fetch: (input, init) =>
    globalThis.fetch(input, {
      ...init,
      credentials: "same-origin",
      signal: callSignal(init?.signal),
    }),
});

/**
 * Whether an error is Gamma asking for a sign-in step. Only a preload's call ends with one: any
 * other call leaves for the step instead, or is over once the user has gone elsewhere (see
 * isAbandonedSignInStep).
 */
export function isSignInStep(error: unknown): boolean {
  return error instanceof ConnectError && error.findDetails(RedirectSchema).length > 0;
}

/** The message of each invalid field of a request, by field name. */
export type FieldErrors<Name extends string = string> = Partial<Record<Name, string>>;

/**
 * The field errors of a failed call. Name the fields that the form shows, to read them by name;
 * Gamma names the fields of the request.
 */
export function fieldErrors<Name extends string = string>(error: unknown): FieldErrors<Name> {
  if (!(error instanceof ConnectError) || error.code !== Code.InvalidArgument) {
    return {};
  }
  const errors: FieldErrors = {};
  for (const details of error.findDetails(FieldViolationsSchema)) {
    for (const violation of details.violations) {
      errors[violation.field] ??= violation.message;
    }
  }
  return errors;
}

/** A message for the user, for errors that are not about a single field. */
export function errorMessage(error: unknown): string {
  if (error instanceof ConnectError) {
    if (error.code === Code.Unavailable || error.code === Code.Unknown) {
      return "Gamma could not be reached. Check your connection and try again.";
    }
    return error.rawMessage || "Something went wrong. Try again.";
  }
  return "Something went wrong. Try again.";
}

/**
 * A message for the user that tells everything an error says, also what it says about single
 * fields: for when there is no form to show those next to, such as once the user has left it.
 */
export function failureMessage(error: unknown): string {
  const message = errorMessage(error);
  const fields = [...new Set(Object.values(fieldErrors(error)))].filter(
    (field) => field !== message,
  );
  return fields.length === 0 ? message : `${message}: ${fields.join(" ")}`;
}

export function hasCode(error: unknown, code: Code): boolean {
  return error instanceof ConnectError && error.code === code;
}

/**
 * Whether an error is one that pages show as a state of their own (see RouteError): something that
 * is missing or not for this user, a sign-in step, or a session that could not be renewed. Nothing
 * went wrong in Gamma or in the page.
 */
export function isExpectedError(error: unknown): boolean {
  return (
    hasCode(error, Code.NotFound) ||
    hasCode(error, Code.PermissionDenied) ||
    isSignInStep(error) ||
    isRenewFailed(error) ||
    isQuietFailure(error)
  );
}

/**
 * Whether trying again may succeed where an error failed: Gamma could not be reached (a network
 * error is Unknown), or failed itself. Anything else, such as something missing or not for this
 * user, fails again.
 */
export function mayPassOnRetry(error: unknown): boolean {
  return (
    hasCode(error, Code.Unavailable) ||
    hasCode(error, Code.Unknown) ||
    hasCode(error, Code.Internal)
  );
}
