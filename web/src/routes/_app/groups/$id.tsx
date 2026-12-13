import { postsBy } from "@/components/groups/posts";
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
  prefetchPeople,
  present,
} from "@/components/groups/queries";
import { isAlumni } from "@/components/groups/alumni";
import { GroupAvatar } from "@/components/directory-images";
import { GroupBanner, MemberGrid } from "@/components/groups/yearbook";
import { Page } from "@/components/page";
import { GroupTechnicalDetails } from "@/components/groups/technical-details";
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
import { refreshDirectory } from "@/lib/refresh-directory";

export const Route = createFileRoute("/_app/groups/$id")({
  loader: async ({ context: { queryClient }, params, ...load }) => {
    const [session] = await Promise.all([
      loadSession(queryClient, load),
      ensureQuery(queryClient, load, GroupsService.method.getGroup, { id: params.id }),
    ]);
    if (session.user?.admin) {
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
          <MemberGrid
            members={postsBy(group.members, (member) => member.userId)}
            labelledBy="group-name"
          />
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

interface Draft {
  name: string;
  from: string;
}

function MyPostNames({ groupId }: { groupId: string }) {
  const queryClient = useQueryClient();
  const userId = useMe().id;
  const { data, dataUpdatedAt } = useSuspenseQuery(groupQuery(groupId));
  const update = useMutation(GroupsService.method.updateMyPostNames, {
    meta: fieldFailuresShownInPlace,
  });
  const [drafts, setDrafts] = useState<ReadonlyMap<string, Draft>>(() => new Map());
  const lastSaves = useSavedChanges<ReadonlyMap<string, string>>(
    { version: data.group?.version, dataUpdatedAt },
    (earlier, later) => new Map([...earlier, ...later]),
  );
  const savedName = (post: GroupMember) =>
    lastSaves.shown?.get(post.postId) ?? post.unofficialPostName;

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
    const sent = data.myPosts.flatMap(({ postId }) => {
      const draft = drafts.get(postId);
      return draft && draft.name !== draft.from
        ? [{ postId, unofficialPostName: draft.name, loadedUnofficialPostName: draft.from }]
        : [];
    });
    if (sent.length === 0) {
      toast.success("Your unofficial post names were saved.");
      return;
    }
    const { unofficialPostNames, groupVersion } = await update.mutateAsync({
      groupId,
      posts: sent,
    });
    const names = new Map(sent.map(({ postId }, i) => [postId, unofficialPostNames[i] ?? ""]));
    const { saved, loaded } = showSavedPostNames(queryClient, {
      groupId,
      userId,
      names,
      groupVersion,
    });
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
    await refreshDirectory(queryClient, "none");
    await queryClient.query(groupsOverviewQuery()).catch(() => undefined);
    await leadTo(() => navigate({ to: "/groups" }));
  }

  return (
    <BusyScope>
      <Card>
        <CardHeader>
          <CardTitle>Group details</CardTitle>
        </CardHeader>
        <CardContent>
          <KeyValue>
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
          <GroupTechnicalDetails value={group.id} label="Group ID" />
          {group.members.length > 0 ? (
            <>
              <h3 className="text-eyebrow text-muted-foreground uppercase">Members</h3>
              <ul className="flex flex-col gap-1">
                {postsBy(group.members, (member) => member.userId).map(
                  ({ id, first: member, posts }) => (
                    <li key={id} className="break-words">
                      <Link to="/users/$id" params={{ id }} className="link">
                        {member.nick}
                      </Link>
                      {posts.map((post, index) => (
                        <span key={post.postId}>
                          <span aria-hidden>{index === 0 ? " - " : " · "}</span>
                          <Link to="/posts/$id" params={{ id: post.postId }} className="link">
                            {post.postName}
                            {post.unofficialPostName ? " - " + post.unofficialPostName : ""}
                          </Link>
                        </span>
                      ))}
                    </li>
                  ),
                )}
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
  const [sentRows, setSentRows] = useState<readonly string[]>([]);

  async function save() {
    setSentRows(state.members.map((member) => member.key));
    await update.mutateAsync({ id: group.id, version, group: toGroupFields(state) });
    await refreshDirectory(queryClient);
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
  return (
    <NotFoundOr error={error} back={{ to: "/groups", label: "Go to all groups" }}>
      This group could not be found.
    </NotFoundOr>
  );
}
