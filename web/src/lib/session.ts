import { createConnectQueryKey, useSuspenseQuery } from "@connectrpc/connect-query";
import { hashKey, type QueryClient } from "@tanstack/react-query";
import { SessionService, type GetSessionResponse } from "@/gen/gamma/web/v1/session_pb";
import { setCsrfToken, transport } from "@/lib/rpc";
import { ensureQuery, type Load } from "@/lib/query";
import { keepRecentSearchesOf } from "@/lib/recent-searches";

export const sessionQueryKey = createConnectQueryKey({
  schema: SessionService.method.getSession,
  input: {},
  transport,
  cardinality: "finite",
});

/**
 * Keeps what depends on the session up to date with the latest session: the CSRF token of rpc.ts,
 * and the recent searches, which are forgotten once the session is no longer their user's.
 */
export function trackSession(queryClient: QueryClient) {
  return queryClient.getQueryCache().subscribe((event) => {
    if (event.type !== "updated" || event.query.queryHash !== hashKey(sessionQueryKey)) {
      return;
    }
    const session = event.query.state.data as GetSessionResponse | undefined;
    if (session) {
      setCsrfToken(session.csrfToken);
      keepRecentSearchesOf(session.user?.id);
    }
  });
}

/** Loads the session. It loads before every page, so pages can rely on it and its CSRF token. */
export async function loadSession(queryClient: QueryClient, load: Load) {
  const session = await ensureQuery(queryClient, load, SessionService.method.getSession, {});
  setCsrfToken(session.csrfToken);
  return session;
}

export function useSession() {
  return useSessionQuery().data;
}

/** When the session was loaded last. */
export function useSessionUpdatedAt(): number {
  return useSessionQuery().dataUpdatedAt;
}

/**
 * The session's query. Only this file names the method: its answer holds the CSRF token, which lint
 * keeps out of any other query (see eslint.config.js).
 */
function useSessionQuery() {
  return useSuspenseQuery(SessionService.method.getSession, {});
}

/** The signed in user. Only use it on pages that require signing in. */
export function useMe() {
  const user = useSession().user;
  if (!user) {
    throw new Error("Not signed in");
  }
  return user;
}
