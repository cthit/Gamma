import { createConnectQueryKey, createQueryOptions } from "@connectrpc/connect-query";
import type { QueryClient } from "@tanstack/react-query";
import { queryKey } from "@/components/people/queries";
import { GroupsService, SuperGroupsService } from "@/gen/gamma/web/v1/groups_pb";
import {
  AcceptedClientsService,
  AccountDeletionService,
  MeService,
} from "@/gen/gamma/web/v1/me_pb";
import { PeopleService, PostService } from "@/gen/gamma/web/v1/people_pb";
import { SearchService } from "@/gen/gamma/web/v1/search_pb";
import { showSaved, type Saved } from "@/lib/query";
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

/**
 * Loads you again after you changed yourself: home, and the header ("Hey, nick!" and the avatar).
 * Neither has versions, so the answer of the change is never shown in them: they may hold
 * something newer by then (see showSaved). Settles once they have loaded, and returns what the
 * change made, for the form that made it to show until then, also when they fail to load.
 */
export async function reloadMe(queryClient: QueryClient): Promise<Saved> {
  const { saved } = showSaved(queryClient, meQueryKey, undefined, { invalidate: false });
  showSaved(queryClient, sessionQueryKey, undefined, { invalidate: false });
  await Promise.all(
    [meQueryKey, sessionQueryKey].map((queryKey) =>
      queryClient.invalidateQueries({ queryKey, exact: true }),
    ),
  );
  return saved;
}

export async function refreshAvatar(queryClient: QueryClient) {
  const keys = [
    queryKey(PeopleService.method.listPeople),
    queryKey(PeopleService.method.getPerson),
    queryKey(PostService.method.getPost),
    queryKey(GroupsService.method.getGroup),
    queryKey(SuperGroupsService.method.getSuperGroup),
    queryKey(SearchService.method.getSearchIndex),
  ];
  const [saved] = await Promise.all([
    reloadMe(queryClient),
    ...keys.map((queryKey) => queryClient.invalidateQueries({ queryKey })),
  ]);
  return saved;
}
