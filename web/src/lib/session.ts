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
