import { createConnectQueryKey, createQueryOptions } from "@connectrpc/connect-query";
import type { QueryClient } from "@tanstack/react-query";
import {
  AcceptedClientsService,
  AccountDeletionService,
  MeService,
} from "@/gen/gamma/web/v1/me_pb";
import { showSaved, type Saved } from "@/lib/query";
import { refreshDirectory } from "@/lib/refresh-directory";
import { transport } from "@/lib/rpc";
import { sessionQueryKey } from "@/lib/session";

export function meQuery() {
  return createQueryOptions(MeService.method.getMe, {}, { transport });
}

export function acceptedClientsQuery() {
  return createQueryOptions(AcceptedClientsService.method.getAcceptedClients, {}, { transport });
}

export function accountDeletionQuery() {
  return createQueryOptions(AccountDeletionService.method.getAccountDeletion, {}, { transport });
}

export const meQueryKey = createConnectQueryKey({
  schema: MeService.method.getMe,
  input: {},
  transport,
  cardinality: "finite",
});

export async function reloadMe(queryClient: QueryClient): Promise<Saved> {
  const { saved } = showSaved(queryClient, meQueryKey, undefined, { invalidate: false });
  showSaved(queryClient, sessionQueryKey, undefined, { invalidate: false });
  await Promise.all([
    queryClient.invalidateQueries({ queryKey: sessionQueryKey, exact: true }),
    refreshDirectory(queryClient, "all"),
  ]);
  return saved;
}
