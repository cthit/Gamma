import { GroupName } from "@/components/groups/group-name";
import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import {
  createFileRoute,
  type ErrorComponentProps,
  Link,
  useNavigate,
} from "@tanstack/react-router";
import { useState } from "react";
import { ConfirmButton } from "@/components/confirm-button";
import { GroupFormFields } from "@/components/groups/group-form";
import {
  rowKey,
  toGroupFields,
  type GroupFieldErrors,
  type GroupFormState,
} from "@/components/groups/group-form-state";
import { GroupImageCard } from "@/components/groups/group-images";
import { NotFoundOr } from "@/components/groups/not-found";
import { showSavedPostNames } from "@/components/groups/post-names";
import {
  groupFormOptionsQuery,
  groupQuery,
  groupsOverviewQuery,
  invalidateGroups,
  prefetchPeople,
  present,
} from "@/components/groups/queries";
import { isAlumni } from "@/components/groups/alumni";
import { GroupAvatar, GroupBanner, MemberGrid } from "@/components/groups/yearbook";
import { Page } from "@/components/page";
import { Copyable } from "@/components/people/copyable";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { Section } from "@/components/section";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import {
  GroupsService,
  YearKind,
  type GetGroupResponse,
  type Group,
  type GroupMember,
} from "@/gen/gamma/web/v1/groups_pb";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { Field } from "@/lib/forms";
import { ensureQuery, useSavedChanges } from "@/lib/query";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { loadSession, useMe } from "@/lib/session";
import { toast } from "@/lib/toast";

export const Route = createFileRoute("/_app/groups/$id")({
  loader: async ({ context: { queryClient }, params, ...load }) => {
    const [session] = await Promise.all([
      loadSession(queryClient, load),
      ensureQuery(queryClient, load, GroupsService.method.getGroup, { id: params.id }),
    ]);
    if (session.user?.admin) {
      // What the edit form needs, so that it opens at once.
      prefetchPeople(queryClient, load);
      await ensureQuery(queryClient, load, GroupsService.method.getGroupFormOptions, {});
    }
  },
  component: GroupPage,
  errorComponent: GroupError,
});

function GroupPage() {
  const { id } = Route.useParams();
  const { data } = useSuspenseQuery(groupQuery(id));
  const group = present(data.group);
  const superGroup = present(group.superGroup);

  const old = isAlumni(superGroup.type);
  // The versions that changes of the group's images made on this page gave it, by the version
  // before: an admin's edit of the group, which holds nothing of its images, follows them.
  const [imageChanges, setImageChanges] = useState<ReadonlyMap<number, number>>(() => new Map());
  const imageSaved = (groupVersion: number) => {
    setImageChanges((current) => new Map(current).set(groupVersion - 1, groupVersion));
  };

  return (
    <Page
      width="narrow"
      back={{ to: "/groups", label: "Groups" }}
      title={<GroupName name={group.prettyName} />}
      titleId="group-name"
      leading={<GroupAvatar groupId={group.id} avatarVersion={group.avatarVersion} size={56} />}
      description={
        <Link
          to="/super-groups/$id"
          params={{ id: superGroup.id }}
          hash={`g-${group.id}`}
          className="inline-flex min-h-6 max-w-full flex-wrap items-center gap-x-1 font-medium text-primary-text hover:underline"
        >
          <GroupName name={superGroup.prettyName} />
          <span>· All years</span>
        </Link>
      }
    >
      <GroupBanner groupId={group.id} bannerVersion={group.bannerVersion} old={old} />

      <Section title="Members" titleId="group-members" level={3}>
        {group.members.length > 0 ? (
          <MemberGrid members={group.members} labelledBy="group-name" />
        ) : (
          <p className="text-muted-foreground">{group.prettyName} has no members yet.</p>
        )}
      </Section>

      {data.myPosts.length > 0 ? <MyPostNames groupId={group.id} /> : null}

      {data.admin ? <AdminCard group={group} data={data} imageChanges={imageChanges} /> : null}

      {data.canEditImages ? (
        <div className="grid items-start gap-4 sm:grid-cols-2">
          <GroupImageCard group={group} kind="avatar" onSaved={imageSaved} />
          <GroupImageCard group={group} kind="banner" onSaved={imageSaved} />
        </div>
      ) : null}
    </Page>
  );
}

/** A name the member typed for a post, and the saved name they started from. */
interface Draft {
  name: string;
  from: string;
}

/** Members give their posts names of their own, such as "Chairman" becoming "Big boss". */
function MyPostNames({ groupId }: { groupId: string }) {
  const queryClient = useQueryClient();
  const userId = useMe().id;
  const { data, dataUpdatedAt } = useSuspenseQuery(groupQuery(groupId));
  const update = useMutation(GroupsService.method.updateMyPostNames, {
    meta: fieldFailuresShownInPlace,
  });
  // What the member typed, by post. The fields are the posts the member has now, so a refetch
  // that adds, removes or reorders posts keeps each draft with its own post, and a post without
  // a draft shows its saved name.
  const [drafts, setDrafts] = useState<ReadonlyMap<string, Draft>>(() => new Map());
  // The names the saves made, shown until the group shows them or something newer: the page may
  // not have taken the answers, such as when it holds the group from before another change. Each
  // save answers with the names it changed only, so it is shown together with the saves before it
  // that the group doesn't show yet.
  const lastSaves = useSavedChanges<ReadonlyMap<string, string>>(
    { version: data.group?.version, dataUpdatedAt },
    (earlier, later) => new Map([...earlier, ...later]),
  );
  /** The saved name of a post, which the field shows and the next change is made from. */
  const savedName = (post: GroupMember) =>
    lastSaves.shown?.get(post.postId) ?? post.unofficialPostName;

  // The errors of the last save, by post: Gamma names the fields by their place in the request.
  const byField = fieldErrors(update.error);
  const errors = new Map(
    (update.variables?.posts ?? []).flatMap(({ postId }, i) => {
      const message = byField[`posts[${i}].unofficialPostName`];
      return message === undefined ? [] : [[postId, message] as const];
    }),
  );

  const posts = data.myPosts.map((post) => ({
    post,
    name: drafts.get(post.postId)?.name ?? savedName(post),
  }));

  async function save() {
    // Only the names the member changed, of the posts they still have, each with the name it was
    // changed from: Gamma saves none of them when someone else changed one meanwhile, and the
    // names the member didn't touch are never sent back over a change made since.
    const sent = data.myPosts.flatMap(({ postId }) => {
      const draft = drafts.get(postId);
      return draft && draft.name !== draft.from
        ? [{ postId, unofficialPostName: draft.name, loadedUnofficialPostName: draft.from }]
        : [];
    });
    if (sent.length === 0) {
      // Nothing changed: there is nothing to save, and nothing to show.
      toast.success("Your unofficial post names were saved.");
      return;
    }
    const { unofficialPostNames, groupVersion } = await update.mutateAsync({
      groupId,
      posts: sent,
    });
    // The names as Gamma saved them, trimmed.
    const names = new Map(sent.map(({ postId }, i) => [postId, unofficialPostNames[i] ?? ""]));
    // Shown at once, here and on home, when the group they show is the one the save changed.
    const { saved, loaded } = showSavedPostNames(queryClient, {
      groupId,
      userId,
      names,
      groupVersion,
    });
    // The fields show the names saved, and the next save changes from them, until the group shows
    // them or something newer, also when it doesn't load again.
    lastSaves.record(names, saved);
    setDrafts(
      (current) =>
        new Map(
          [...current].filter(([postId, draft]) =>
            names.has(postId) ? false : draft.name !== draft.from,
          ),
        ),
    );
    toast.success("Your unofficial post names were saved.");
    await loaded;
  }

  return (
    <RpcForm onSave={save}>
      <Card>
        <CardHeader>
          <CardTitle>Your unofficial post names</CardTitle>
        </CardHeader>
        <CardContent>
          <p className="text-muted-foreground">
            &apos;Chairman&apos; is a bit boring. Give your post a name of your own; it shows up
            next to it everywhere.
          </p>
          <div className="flex flex-col gap-5">
            {posts.map(({ post, name }) => (
              <Field key={post.postId} label={post.postName} error={errors.get(post.postId)}>
                {(control) => (
                  <Input
                    {...control}
                    autoComplete="off"
                    value={name}
                    onChange={(event) => {
                      const value = event.currentTarget.value;
                      const from = savedName(post);
                      setDrafts((current) =>
                        new Map(current).set(post.postId, {
                          name: value,
                          // The saved name when the member started typing in this field.
                          from: current.get(post.postId)?.from ?? from,
                        }),
                      );
                    }}
                  />
                )}
              </Field>
            ))}
          </div>
        </CardContent>
        <CardFooter>
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

/** The group's details, which only admins see, and where they edit or delete it. */
function AdminCard({
  group,
  data,
  imageChanges,
}: {
  group: Group;
  data: GetGroupResponse;
  imageChanges: ReadonlyMap<number, number>;
}) {
  const [editing, setEditing] = useState(false);
  return editing ? (
    <EditGroup
      group={group}
      data={data}
      imageChanges={imageChanges}
      onDone={() => {
        setEditing(false);
      }}
    />
  ) : (
    <GroupDetails
      group={group}
      data={data}
      onEdit={() => {
        setEditing(true);
      }}
    />
  );
}

function GroupDetails({
  group,
  data,
  onEdit,
}: {
  group: Group;
  data: GetGroupResponse;
  onEdit: () => void;
}) {
  const { admin } = data;
  const superGroup = present(group.superGroup);
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const remove = useMutation(GroupsService.method.deleteGroup);

  async function deleteGroup({ leadTo }: ActionContext) {
    await remove.mutateAsync({ id: group.id });
    await invalidateGroups(queryClient, "none");
    // The page navigated to opens complete. An error is left for it to load again and show.
    await queryClient.query(groupsOverviewQuery()).catch(() => undefined);
    await leadTo(() => navigate({ to: "/groups" }));
  }

  return (
    // Delete and Edit are done one at a time, and are disabled until the page has left.
    <BusyScope>
      <Card>
        <CardHeader>
          <CardTitle>Group details</CardTitle>
        </CardHeader>
        <CardContent>
          <KeyValue>
            <KeyValueRow name="Id">
              <Copyable value={group.id} label="group id" />
            </KeyValueRow>
            <KeyValueRow name="Name">{admin?.name}</KeyValueRow>
            <KeyValueRow name="Pretty name">
              <GroupName name={group.prettyName} />
            </KeyValueRow>
            <KeyValueRow name="Super group">
              <Link to="/super-groups/$id" params={{ id: superGroup.id }} className="link">
                <GroupName name={superGroup.prettyName} />
              </Link>
            </KeyValueRow>
          </KeyValue>
          {group.members.length > 0 ? (
            <>
              <h3 className="text-eyebrow text-muted-foreground uppercase">Members</h3>
              <ul className="flex flex-col gap-1">
                {group.members.map((member) => (
                  <li key={`${member.userId}-${member.postId}`} className="break-words">
                    <Link to="/users/$id" params={{ id: member.userId }} className="link">
                      {member.nick}
                    </Link>
                    <span aria-hidden> - </span>
                    <Link to="/posts/$id" params={{ id: member.postId }} className="link">
                      {member.postName}
                      {member.unofficialPostName ? ` - ${member.unofficialPostName}` : ""}
                    </Link>
                  </li>
                ))}
              </ul>
            </>
          ) : null}
        </CardContent>
        <CardFooter>
          <ConfirmButton
            title="Delete the group?"
            description="Are you sure you want to delete this group?"
            confirm="Delete"
            action={deleteGroup}
          >
            Delete
          </ConfirmButton>
          <Button variant="secondary" onClick={onEdit}>
            Edit
          </Button>
        </CardFooter>
      </Card>
    </BusyScope>
  );
}

function EditGroup({
  group,
  data,
  imageChanges,
  onDone,
}: {
  group: Group;
  data: GetGroupResponse;
  imageChanges: ReadonlyMap<number, number>;
  onDone: () => void;
}) {
  const queryClient = useQueryClient();
  const { data: options } = useSuspenseQuery(groupFormOptionsQuery());
  const update = useMutation(GroupsService.method.updateGroup, {
    meta: fieldFailuresShownInPlace,
  });
  // The version the form was loaded with: saving fails if someone else saved meanwhile. A change of
  // the group's images made on this page since only changes what the form doesn't hold, so the
  // form takes the version it gave the group.
  const [loadedVersion] = useState(data.admin?.version ?? 0);
  let version = loadedVersion;
  for (let next = imageChanges.get(version); next !== undefined; next = imageChanges.get(version)) {
    version = next;
  }
  const [state, setState] = useState<GroupFormState>(() => ({
    name: data.admin?.name ?? "",
    prettyName: data.admin?.baseName ?? "",
    yearKind: data.admin?.yearKind ?? YearKind.NONE,
    yearStart: data.admin?.yearStart?.toString() ?? "",
    superGroupId: present(group.superGroup).id,
    members: group.members.map((member) => ({
      key: rowKey(),
      userId: member.userId,
      nick: member.nick,
      postId: member.postId,
      unofficialPostName: member.unofficialPostName,
    })),
  }));
  const errors: GroupFieldErrors = fieldErrors(update.error);
  // The rows of members that the last save sent, which its errors are about.
  const [sentRows, setSentRows] = useState<readonly string[]>([]);

  async function save() {
    setSentRows(state.members.map((member) => member.key));
    await update.mutateAsync({ id: group.id, version, group: toGroupFields(state) });
    await invalidateGroups(queryClient);
  }

  return (
    <RpcForm onSave={save} onSaved={onDone}>
      <Card>
        <CardHeader>
          <CardTitle>Edit group details</CardTitle>
        </CardHeader>
        <CardContent>
          <div className="flex flex-col gap-5">
            <input type="hidden" name="version" value={version} />
            <GroupFormFields
              state={state}
              onChange={(change) => {
                setState((current) => ({ ...current, ...change }));
              }}
              options={options}
              errors={errors}
              sentRows={sentRows}
            />
          </div>
        </CardContent>
        <CardFooter>
          <Button variant="secondary" onClick={onDone}>
            Cancel
          </Button>
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

function GroupError({ error }: ErrorComponentProps) {
  const { id } = Route.useParams();
  return (
    <NotFoundOr error={error} back={{ to: "/groups", label: "Go to all groups" }}>
      Group with the id: [{id}] was not found.
    </NotFoundOr>
  );
}
