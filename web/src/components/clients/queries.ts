import { Code, ConnectError } from "@connectrpc/connect";
import { createConnectQueryKey } from "@connectrpc/connect-query";
import type { QueryClient } from "@tanstack/react-query";
import { ApiKeysService, ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import type { Load } from "@/lib/query";
import { loadSession } from "@/lib/session";

/**
 * Shows "unauthorized" in place of a page that only admins can use, such as a form whose calls
 * Gamma only accepts from admins. Gamma checks every call itself; this only spares others a form
 * they can't submit.
 */
export async function requireAdminPage(queryClient: QueryClient, load: Load) {
  const session = await loadSession(queryClient, load);
  if (!session.user?.admin) {
    throw new ConnectError("You are not authorized to view this page.", Code.PermissionDenied);
  }
}

/**
 * Forgets the lists of clients, so that the next page that shows one loads it again instead of
 * showing a client that was just created or deleted a moment late.
 */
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
}

export function forgetApiKeyList(queryClient: QueryClient) {
  queryClient.removeQueries({
    queryKey: createConnectQueryKey({
      schema: ApiKeysService.method.listApiKeys,
      cardinality: undefined,
    }),
  });
}
