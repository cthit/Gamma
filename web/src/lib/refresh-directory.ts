import { createConnectQueryKey } from "@connectrpc/connect-query";
import type { QueryClient } from "@tanstack/react-query";
import { ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import {
  GroupsService,
  SuperGroupsService,
  SuperGroupTypesService,
} from "@/gen/gamma/web/v1/groups_pb";
import { MeService } from "@/gen/gamma/web/v1/me_pb";
import { PeopleService, PostService } from "@/gen/gamma/web/v1/people_pb";
import { SearchService } from "@/gen/gamma/web/v1/search_pb";

const shownFromTheDirectory = [
  createConnectQueryKey({ schema: GroupsService, cardinality: undefined }),
  createConnectQueryKey({ schema: SuperGroupsService, cardinality: undefined }),
  createConnectQueryKey({ schema: SuperGroupTypesService, cardinality: undefined }),
  createConnectQueryKey({ schema: PeopleService, cardinality: undefined }),
  createConnectQueryKey({ schema: PostService, cardinality: undefined }),
  createConnectQueryKey({ schema: SearchService, cardinality: undefined }),
  createConnectQueryKey({ schema: MeService.method.getMe, cardinality: undefined }),
  createConnectQueryKey({ schema: ClientsService.method.getClient, cardinality: undefined }),
  createConnectQueryKey({
    schema: ClientsService.method.getClientFormOptions,
    cardinality: undefined,
  }),
];

export async function refreshDirectory(
  queryClient: QueryClient,
  refetch: "all" | "active" | "none" = "active",
) {
  await Promise.all(
    shownFromTheDirectory.map((queryKey) =>
      queryClient.invalidateQueries({ queryKey, refetchType: refetch }),
    ),
  );
}
