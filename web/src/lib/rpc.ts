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

const LEAVE_TIMEOUT = 10_000;

const quietFailures = new WeakSet<ConnectError>();

const abandonedSteps = new WeakSet<ConnectError>();

function quietFailure(message: string): ConnectError {
  const error = new ConnectError(message, Code.Canceled);
  quietFailures.add(error);
  return error;
}

export function departedFailure(): ConnectError {
  return quietFailure("The page was left before Gamma answered.");
}

export function isQuietFailure(error: unknown): error is ConnectError {
  return error instanceof ConnectError && quietFailures.has(error);
}

export function isAbandonedSignInStep(error: unknown): error is ConnectError {
  return error instanceof ConnectError && abandonedSteps.has(error);
}

export function loadPage(location: string): Promise<never> {
  window.location.assign(samePath(location) ?? "/");
  return new Promise<never>((_resolve, reject) => {
    window.setTimeout(() => {
      reject(quietFailure("The page that Gamma sent you to did not open. Try again."));
    }, LEAVE_TIMEOUT);
  });
}

export function loadNextPage(location: string): Promise<never> {
  return loadPage(location).catch(() => {
    toast.error("The page did not open. Reload the page.", { reload: shownPage() });
    return new Promise<never>(() => undefined);
  });
}

const RELOAD_KEY = "gamma.reloaded-for-new-token";

function pageOf(location: string): string {
  const url = new URL(location, window.location.origin);
  return url.pathname + url.search;
}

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

const renewFailures = new WeakSet<ConnectError>();

export function isRenewFailed(error: unknown): error is ConnectError {
  return error instanceof ConnectError && renewFailures.has(error);
}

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
    throw failed;
  }
  return loadPage(page);
}

export interface Load {
  preload: boolean;
  location: {
    pathname: string;
    searchStr: string;
    href: string;
    state: { __TSR_key?: string | undefined };
  };
}

const preloadKey = createContextKey(false, { description: "a call of a preload" });
const pageKey = createContextKey<string | undefined>(undefined, {
  description: "the page a call is for",
});
const navigationKey = createContextKey<number | undefined>(undefined, {
  description: "the navigation a call loads a page for",
});
const leavingKey = createContextKey<(() => void) | undefined>(undefined, {
  description: "told as the call leaves the page",
});

export function keptCall(release: () => void): ContextValues {
  const contextValues = createContextValues();
  contextValues.set(leavingKey, release);
  return contextValues;
}

export function loadContext(load: Load): ContextValues {
  const contextValues = createContextValues();
  if (load.preload) {
    contextValues.set(preloadKey, true);
  } else {
    contextValues.set(pageKey, load.location.pathname + load.location.searchStr);
    contextValues.set(navigationKey, currentNavigation());
  }
  return contextValues;
}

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

function currentPage(): string {
  return window.location.pathname + window.location.search;
}

function pageHeader(page: string): string | undefined {
  try {
    return page.replace(/[^\x21\x23-\x3b\x3d\x3f-\x5a\x5f\x61-\x7a\x7e]+/gu, (characters) =>
      encodeURIComponent(characters),
    );
  } catch {
    return undefined;
  }
}

let callsRouter: AnyRouter | undefined;

export function bindCallsTo(router: AnyRouter): void {
  callsRouter = router;
}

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
    if (request.header.has(CSRF_HEADER) && request.service.typeName !== SessionService.typeName) {
      reloadedFor = undefined;
    }
    return response;
  } catch (error) {
    const connectError = ConnectError.from(error);
    const redirect = connectError.findDetails(RedirectSchema)[0];
    if (redirect?.sessionEnded) {
      request.contextValues.get(leavingKey)?.();
      return loadNextPage(redirect.location);
    }
    if (redirect && stillThere !== undefined) {
      if (!stillThere()) {
        const abandoned = quietFailure(
          "You went elsewhere before Gamma answered, and it asked you to sign in first, so nothing was done.",
        );
        abandonedSteps.add(abandoned);
        throw abandoned;
      }
      request.contextValues.get(leavingKey)?.();
      return redirect.reload ? reloadForNewToken(redirect.location) : loadPage(redirect.location);
    }
    throw connectError;
  }
};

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

export function isSignInStep(error: unknown): boolean {
  return error instanceof ConnectError && error.findDetails(RedirectSchema).length > 0;
}

export type FieldErrors<Name extends string = string> = Partial<Record<Name, string>>;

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

export function errorMessage(error: unknown): string {
  if (error instanceof ConnectError) {
    if (error.code === Code.Unavailable || error.code === Code.Unknown) {
      return "Gamma could not be reached. Check your connection and try again.";
    }
    return error.rawMessage || "Something went wrong. Try again.";
  }
  return "Something went wrong. Try again.";
}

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

export function isExpectedError(error: unknown): boolean {
  return (
    hasCode(error, Code.NotFound) ||
    hasCode(error, Code.PermissionDenied) ||
    isSignInStep(error) ||
    isRenewFailed(error) ||
    isQuietFailure(error)
  );
}

export function mayPassOnRetry(error: unknown): boolean {
  return (
    hasCode(error, Code.Unavailable) ||
    hasCode(error, Code.Unknown) ||
    hasCode(error, Code.Internal)
  );
}
