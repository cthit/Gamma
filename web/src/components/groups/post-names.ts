import type { QueryClient } from "@tanstack/react-query";
import type { GetGroupResponse, GroupMember } from "@/gen/gamma/web/v1/groups_pb";
import type { GetMeResponse } from "@/gen/gamma/web/v1/me_pb";
import { meQueryKey } from "@/components/me/queries";
import { showSaved, type Saved } from "@/lib/query";
import { groupQuery } from "./queries";
import { refreshDirectory } from "@/lib/refresh-directory";

export interface SavedPostNames {
  groupId: string;
  userId: string;
  names: ReadonlyMap<string, string>;
  groupVersion: number | undefined;
}

export function showSavedPostNames(
  queryClient: QueryClient,
  saved: SavedPostNames,
): { saved: Saved; loaded: Promise<void> } {
  const { groupVersion } = saved;
  const rename = (member: GroupMember): GroupMember => {
    const name = member.userId === saved.userId ? saved.names.get(member.postId) : undefined;
    return name === undefined ? member : { ...member, unofficialPostName: name };
  };
  const { saved: shown } = showSaved<GetGroupResponse>(
    queryClient,
    groupQuery(saved.groupId).queryKey,
    groupVersion === undefined
      ? undefined
      : {
          kind: "change",
          version: (data) => data.group?.version,
          saved: groupVersion,
          patch: (data) =>
            data.group
              ? {
                  ...data,
                  group: {
                    ...data.group,
                    version: groupVersion,
                    members: data.group.members.map(rename),
                  },
                  myPosts: data.myPosts.map(rename),
                  admin: data.admin && { ...data.admin, version: groupVersion },
                }
              : data,
        },
    { invalidate: false },
  );
  showSaved<GetMeResponse>(
    queryClient,
    meQueryKey,
    groupVersion === undefined
      ? undefined
      : {
          kind: "change",
          version: (me) =>
            me.memberships.find((membership) => membership.groupId === saved.groupId)?.groupVersion,
          saved: groupVersion,
          patch: (me) => ({
            ...me,
            memberships: me.memberships.map((membership) =>
              membership.groupId === saved.groupId
                ? {
                    ...membership,
                    ownPostName: saved.names.get(membership.postId) ?? membership.ownPostName,
                    groupVersion,
                  }
                : membership,
            ),
          }),
        },
    { invalidate: false },
  );
  return { saved: shown, loaded: refreshDirectory(queryClient) };
}
