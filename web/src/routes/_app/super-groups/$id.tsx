import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import {
  createFileRoute,
  type ErrorComponentProps,
  Link,
  useNavigate,
} from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useState } from "react";
import { ConfirmAction } from "@/components/groups/confirm";
import { NotFoundOr } from "@/components/groups/not-found";
import {
  groupsOverviewQuery,
  invalidateGroups,
  present,
  superGroupQuery,
} from "@/components/groups/queries";
import {
  SuperGroupFormFields,
  type SuperGroupFormState,
} from "@/components/groups/super-group-form";
import { isAlumni } from "@/components/groups/alumni";
import { GroupAvatar, GroupBanner, MemberGrid } from "@/components/groups/yearbook";
import { Page } from "@/components/page";
import { Copyable } from "@/components/people/copyable";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { SuperGroupsService, type GetSuperGroupResponse } from "@/gen/gamma/web/v1/groups_pb";
import { fieldErrors } from "@/lib/rpc";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { RpcForm } from "@/lib/rpc-form";
import { toast } from "@/lib/toast";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/super-groups/$id")({
  loader: ({ context: { queryClient }, params, ...load }) =>
    ensureQuery(queryClient, load, SuperGroupsService.method.getSuperGroup, { id: params.id }),
  component: SuperGroupPage,
  errorComponent: SuperGroupError,
});

/** A super group's yearbook: every group, newest first, with its people. */
function SuperGroupPage() {
  const { id } = Route.useParams();
  const { data } = useSuspenseQuery(superGroupQuery(id));
  const { groups, admin } = data;
  const superGroup = present(data.superGroup);
  const old = isAlumni(superGroup.type);

  return (
    <Page
      width="narrow"
      back={{ to: "/groups", label: "Groups" }}
      title={superGroup.prettyName}
      titleId="sg-name"
      description={
        superGroup.enDescription ? (
          <p className="max-w-prose">{superGroup.enDescription}</p>
        ) : undefined
      }
      actions={
        admin ? (
          <Button asChild variant="secondary">
            <Link to="/groups/create" search={{ superGroup: superGroup.id }}>
              <Plus aria-hidden />
              New group
            </Link>
          </Button>
        ) : null
      }
    >
      {admin ? <AdminCard data={data} /> : null}

      {groups.length > 1 ? (
        <div className="sticky top-header z-10 -my-2 bg-background/95 py-2 backdrop-blur supports-[backdrop-filter]:bg-background/85">
          {/* One line that scrolls sideways on its own, so it never covers much of the page. */}
          <nav aria-label="Groups" className="max-w-full overflow-x-auto">
            <ul className="flex w-max gap-1 rounded-lg border bg-muted p-1">
              {groups.map((group) => (
                <li key={group.id}>
                  <a
                    href={`#g-${group.id}`}
                    className="inline-flex h-10 items-center rounded-md px-3 text-sm font-medium text-muted-foreground tabular-nums transition-colors duration-150 hover:bg-card hover:text-foreground sm:h-8"
                  >
                    {group.yearsOrName}
                  </a>
                </li>
              ))}
            </ul>
          </nav>
        </div>
      ) : null}

      {groups.length > 0 ? (
        <div className="flex flex-col">
          {groups.map((group) => (
            <section
              key={group.id}
              id={`g-${group.id}`}
              aria-label={group.prettyName}
              className="flex scroll-mt-[calc(var(--spacing-header)+4.5rem)] flex-col gap-4 py-8 not-first:border-t first:pt-2"
            >
              <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
                <GroupAvatar
                  groupId={group.id}
                  avatarVersion={group.avatarVersion}
                  size={40}
                  lazy
                />
                <h3 className="min-w-0 flex-1 text-heading break-words tabular-nums">
                  <Link
                    to="/groups/$id"
                    params={{ id: group.id }}
                    className="hover:text-primary-text hover:underline"
                  >
                    {group.yearsOrName}
                  </Link>
                </h3>
                {admin ? (
                  <Button asChild variant="secondary" size="sm">
                    <Link to="/groups/$id" params={{ id: group.id }}>
                      Edit group
                    </Link>
                  </Button>
                ) : null}
              </div>
              <GroupBanner groupId={group.id} bannerVersion={group.bannerVersion} old={old} lazy />
              {group.members.length > 0 ? <MemberGrid members={group.members} /> : null}
            </section>
          ))}
        </div>
      ) : (
        <p className="text-muted-foreground">{superGroup.prettyName} has no groups yet.</p>
      )}
    </Page>
  );
}

/** The super group's details, which only admins see, and where they edit or delete it. */
function AdminCard({ data }: { data: GetSuperGroupResponse }) {
  const [editing, setEditing] = useState(false);
  return editing ? (
    <EditSuperGroup
      data={data}
      onDone={() => {
        setEditing(false);
      }}
    />
  ) : (
    <SuperGroupDetails
      data={data}
      onEdit={() => {
        setEditing(true);
      }}
    />
  );
}

function SuperGroupDetails({ data, onEdit }: { data: GetSuperGroupResponse; onEdit: () => void }) {
  const { admin, groups } = data;
  const superGroup = present(data.superGroup);
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const remove = useMutation(SuperGroupsService.method.deleteSuperGroup);

  async function deleteSuperGroup({ leadTo }: ActionContext) {
    await remove.mutateAsync({ id: superGroup.id });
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
          <CardTitle>Super group details</CardTitle>
        </CardHeader>
        <CardContent>
          <KeyValue>
            <KeyValueRow name="Id">
              <Copyable value={superGroup.id} label="super group id" />
            </KeyValueRow>
            <KeyValueRow name="Name">{admin?.name}</KeyValueRow>
            <KeyValueRow name="Pretty name">{superGroup.prettyName}</KeyValueRow>
            <KeyValueRow name="Swedish description">{admin?.svDescription}</KeyValueRow>
            <KeyValueRow name="English description">{superGroup.enDescription}</KeyValueRow>
            <KeyValueRow name="Type">
              <Link to="/types/$type" params={{ type: superGroup.type }} className="link">
                {superGroup.type}
              </Link>
            </KeyValueRow>
          </KeyValue>
        </CardContent>
        <CardFooter>
          <Button variant="secondary" onClick={onEdit}>
            Edit
          </Button>
          {groups.length === 0 ? (
            <ConfirmAction
              title="Delete the super group?"
              description="Are you sure you want to delete this super group?"
              action="Delete"
              onConfirm={deleteSuperGroup}
            >
              <Button variant="destructive">Delete</Button>
            </ConfirmAction>
          ) : null}
        </CardFooter>
      </Card>
    </BusyScope>
  );
}

function EditSuperGroup({ data, onDone }: { data: GetSuperGroupResponse; onDone: () => void }) {
  const { admin } = data;
  const superGroup = present(data.superGroup);
  const queryClient = useQueryClient();
  const update = useMutation(SuperGroupsService.method.updateSuperGroup, {
    meta: fieldFailuresShownInPlace,
  });
  // The version the form was loaded with: saving fails if someone else saved meanwhile.
  const [version] = useState(admin?.version ?? 0);
  const [state, setState] = useState<SuperGroupFormState>(() => ({
    name: admin?.name ?? "",
    prettyName: superGroup.prettyName,
    svDescription: admin?.svDescription ?? "",
    enDescription: superGroup.enDescription,
    type: superGroup.type,
  }));
  const errors = fieldErrors<keyof SuperGroupFormState>(update.error);

  async function save() {
    await update.mutateAsync({ id: superGroup.id, version, superGroup: state });
    await invalidateGroups(queryClient);
    toast.success("Super group updated");
  }

  return (
    <RpcForm onSave={save} onSaved={onDone}>
      <Card>
        <CardHeader>
          <CardTitle className="break-words">Edit {superGroup.prettyName}</CardTitle>
        </CardHeader>
        <CardContent>
          <div className="flex flex-col gap-5">
            <input type="hidden" name="version" value={version} />
            <SuperGroupFormFields
              state={state}
              onChange={(change) => {
                setState((current) => ({ ...current, ...change }));
              }}
              types={admin?.types ?? []}
              errors={errors}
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

function SuperGroupError({ error }: ErrorComponentProps) {
  const { id } = Route.useParams();
  return (
    <NotFoundOr error={error} back={{ to: "/groups", label: "Go to all super groups" }}>
      Super group with the id: [{id}] was not found.
    </NotFoundOr>
  );
}
