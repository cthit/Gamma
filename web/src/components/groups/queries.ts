import { Code, ConnectError } from "@connectrpc/connect";
import { createConnectQueryKey, createQueryOptions } from "@connectrpc/connect-query";
import type { QueryClient } from "@tanstack/react-query";
import {
  GroupsService,
  SuperGroupsService,
  SuperGroupTypesService,
} from "@/gen/gamma/web/v1/groups_pb";
import { MeService } from "@/gen/gamma/web/v1/me_pb";
import { PeopleService } from "@/gen/gamma/web/v1/people_pb";
import { SearchService } from "@/gen/gamma/web/v1/search_pb";
import { transport } from "@/lib/rpc";
import { loadSession } from "@/lib/session";
import { prefetchQuery, type Load } from "@/lib/query";

export const groupsOverviewQuery = () =>
  createQueryOptions(GroupsService.method.getGroupsOverview, {}, { transport });

export const groupQuery = (id: string) =>
  createQueryOptions(GroupsService.method.getGroup, { id }, { transport });

export const groupFormOptionsQuery = () =>
  createQueryOptions(GroupsService.method.getGroupFormOptions, {}, { transport });

export const nextGroupQuery = (superGroupId: string) =>
  createQueryOptions(GroupsService.method.suggestNextGroup, { superGroupId }, { transport });

export const superGroupQuery = (id: string) =>
  createQueryOptions(SuperGroupsService.method.getSuperGroup, { id }, { transport });

export const superGroupTypesQuery = () =>
  createQueryOptions(SuperGroupTypesService.method.listSuperGroupTypes, {}, { transport });

export const superGroupTypeQuery = (type: string) =>
  createQueryOptions(SuperGroupTypesService.method.getSuperGroupType, { type }, { transport });

/** Everyone, for the member pickers of the group forms. Loads in the background. */
export function prefetchPeople(queryClient: QueryClient, load: Load) {
  void prefetchQuery(queryClient, load, SearchService.method.getSearchIndex, {});
}

/**
 * After a change to groups: everything that shows groups loads again. That is the search, home
 * (your groups, with your own names for your posts) and people's pages and the people page too.
 * After deleting, use `refetch: "none"`, so the page of what is gone isn't asked for again.
 */
export async function invalidateGroups(
  queryClient: QueryClient,
  refetch: "active" | "none" = "active",
) {
  const queryKeys = [
    ...[GroupsService, SuperGroupsService, SuperGroupTypesService, SearchService].map((schema) =>
      createConnectQueryKey({ schema, cardinality: undefined }),
    ),
    createConnectQueryKey({ schema: MeService.method.getMe, cardinality: undefined }),
    createConnectQueryKey({ schema: PeopleService.method.getPerson, cardinality: undefined }),
    createConnectQueryKey({ schema: PeopleService.method.listPeople, cardinality: undefined }),
  ];
  await Promise.all(
    queryKeys.map((queryKey) => queryClient.invalidateQueries({ queryKey, refetchType: refetch })),
  );
}

/**
 * For pages only admins can use. Gamma turns others away too; this shows them "unauthorized"
 * instead of asking Gamma, also when a link to the page is only hovered.
 */
export async function requireAdmin(queryClient: QueryClient, load: Load) {
  const session = await loadSession(queryClient, load);
  if (!session.user?.admin) {
    throw new ConnectError("You are not authorized to view this page.", Code.PermissionDenied);
  }
}

/** A message field that Gamma always sets, which protobuf can't say. */
export function present<T>(value: T | undefined): T {
  if (value === undefined) {
    throw new Error("Gamma left out a field that it always sends");
  }
  return value;
}
