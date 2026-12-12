import { Code, ConnectError } from "@connectrpc/connect";
import { createConnectQueryKey } from "@connectrpc/connect-query";
import type { QueryClient } from "@tanstack/react-query";
import { ApiKeysService, ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import type { Load } from "@/lib/query";
import { loadSession } from "@/lib/session";

export async function requireAdminPage(queryClient: QueryClient, load: Load) {
  const session = await loadSession(queryClient, load);
  if (!session.user?.admin) {
    throw new ConnectError("You are not authorized to view this page.", Code.PermissionDenied);
  }
}

export function forgetClientLists(queryClient: QueryClient) {
  for (const queryKey of [
    createConnectQueryKey({
      schema: ClientsService.method.listOfficialClients,
      cardinality: undefined,
    }),
    createConnectQueryKey({ schema: ClientsService.method.listMyClients, cardinality: undefined }),
    createConnectQueryKey({
      schema: ClientsService.method.listUserClients,
      cardinality: undefined,
    }),
  ]) {
    queryClient.removeQueries({ queryKey });
  }
  forgetApiKeyList(queryClient);
}

export function forgetApiKeyList(queryClient: QueryClient) {
  queryClient.removeQueries({
    queryKey: createConnectQueryKey({
      schema: ApiKeysService.method.listApiKeys,
      cardinality: undefined,
    }),
  });
}
