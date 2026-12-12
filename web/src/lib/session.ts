import { createConnectQueryKey, useSuspenseQuery } from "@connectrpc/connect-query";
import { hashKey, type QueryClient } from "@tanstack/react-query";
import {
  SessionService,
  type GetSessionResponse,
  type SessionUser,
} from "@/gen/gamma/web/v1/session_pb";
import { leaveDocument, onDocumentLeft } from "@/lib/document-left";
import { setCsrfToken, transport } from "@/lib/rpc";
import { ensureQuery, loadQueryOptions, type Load } from "@/lib/query";
import { keepRecentSearchesOf } from "@/lib/recent-searches";

export const sessionQueryKey = createConnectQueryKey({
  schema: SessionService.method.getSession,
  input: {},
  transport,
  cardinality: "finite",
});

export function trackSession(queryClient: QueryClient) {
  let current: SessionUser | undefined;
  const channel =
    typeof BroadcastChannel === "undefined" ? undefined : new BroadcastChannel("gamma-session");
  function verify() {
    if (current) void queryClient.refetchQueries({ queryKey: sessionQueryKey, exact: true });
  }
  window.addEventListener("focus", verify);
  channel?.addEventListener("message", verify);
  const hash = hashKey(sessionQueryKey);
  const unsubscribe = queryClient.getQueryCache().subscribe((event) => {
    if (
      event.type !== "updated" ||
      event.action.type !== "success" ||
      event.query.queryHash !== hash
    ) {
      return;
    }
    const { user, csrfToken } = event.query.state.data as GetSessionResponse;
    const previous = current;
    current = user;
    setCsrfToken(csrfToken);
    keepRecentSearchesOf(user?.id);
    if (previous && (previous.id !== user?.id || previous.admin !== user.admin)) {
      leaveDocument();
      if (!user) window.location.replace("/login");
      else if (previous.id !== user.id) window.location.replace("/");
      else window.location.reload();
      return;
    }
    if (!previous && (user || signedOut())) channel?.postMessage("verify");
  });
  onDocumentLeft(() => {
    unsubscribe();
    window.removeEventListener("focus", verify);
    channel?.close();
  });
}

function signedOut() {
  const search = new URLSearchParams(window.location.search);
  return window.location.pathname === "/login" && (search.has("logout") || search.has("deleted"));
}

let pagePath = window.location.pathname;

export function loadPageSession(queryClient: QueryClient, load: Load) {
  const changedPage = !load.preload && pagePath !== load.location.pathname;
  if (!load.preload) pagePath = load.location.pathname;
  if (changedPage && queryClient.getQueryData<GetSessionResponse>(sessionQueryKey)?.user?.admin) {
    return queryClient.query({
      ...loadQueryOptions(load, SessionService.method.getSession, {}),
      staleTime: 0,
    });
  }
  return loadSession(queryClient, load);
}

export async function loadSession(queryClient: QueryClient, load: Load) {
  const session = await ensureQuery(queryClient, load, SessionService.method.getSession, {});
  setCsrfToken(session.csrfToken);
  return session;
}

export function useSession() {
  return useSessionQuery().data;
}

export function useSessionUpdatedAt(): number {
  return useSessionQuery().dataUpdatedAt;
}

function useSessionQuery() {
  return useSuspenseQuery(SessionService.method.getSession, {});
}

export function useMe() {
  const user = useSession().user;
  if (!user) {
    throw new Error("Not signed in");
  }
  return user;
}
