import type { QueryClient } from "@tanstack/react-query";
import type { GetGroupResponse, GroupMember } from "@/gen/gamma/web/v1/groups_pb";
import type { GetMeResponse } from "@/gen/gamma/web/v1/me_pb";
import { meQueryKey } from "@/components/me/queries";
import { showSaved, type Saved } from "@/lib/query";
import { groupQuery, invalidateGroups } from "./queries";

/** Unofficial post names of a member in a group that Gamma just saved. */
export interface SavedPostNames {
  groupId: string;
  userId: string;
  /** The names as saved, trimmed, by post id: "" for none. */
  names: ReadonlyMap<string, string>;
  /** The group's version after the save, if it changed anything. */
  groupVersion: number | undefined;
}

/**
 * Shows post names that a member saved, from home or from the group's page, on both at once: the
 * name each page shows is the one its next save changes from, so a page that still showed the name
 * from before would have that save refused. Both, and everything else that shows them, load again
 * once, with invalidateGroups, which the returned promise waits for.
 *
 * Only a group or membership loaded at the version right before the save is changed, to the
 * version the save gave it: it differs from the group as saved only in these names (see showSaved).
 * One loaded after a later change, such as another admin's new name for the post, is newer than
 * the answer, and showing the saved name in it would show an older name as the newer one, for an
 * admin's edit to send back with a valid version. One loaded before an earlier change misses that
 * change. Both are left as they are until they load again: the field that saved the names shows
 * them meanwhile, from what this returns at once.
 */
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
                  // An admin's edit of the group starts from this version.
                  admin: data.admin && { ...data.admin, version: groupVersion },
                }
              : data,
        },
    { invalidate: false },
  );
  // Home holds the member's memberships, each of a group at its own version: only those of this
  // group at the version right before are changed.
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
  return { saved: shown, loaded: invalidateGroups(queryClient) };
}
