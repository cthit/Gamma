import { postsBy } from "@/components/groups/posts";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { GroupName } from "@/components/groups/group-name";
import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import {
  createFileRoute,
  type ErrorComponentProps,
  Link,
  useNavigate,
  useLocation,
} from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useState } from "react";
import { ConfirmButton } from "@/components/confirm-button";
import { NotFoundOr } from "@/components/groups/not-found";
import { groupsOverviewQuery, present, superGroupQuery } from "@/components/groups/queries";
import {
  SuperGroupFormFields,
  type SuperGroupFormState,
} from "@/components/groups/super-group-form";
import { isAlumni, superGroupEdit } from "@/components/groups/alumni";
import { GroupAvatar } from "@/components/directory-images";
import { GroupBanner, MemberGrid } from "@/components/groups/yearbook";
import { Page } from "@/components/page";
import { GroupTechnicalDetails } from "@/components/groups/technical-details";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import {
  SuperGroupsService,
  type YearbookGroup,
  type GetSuperGroupResponse,
} from "@/gen/gamma/web/v1/groups_pb";
import { fieldErrors } from "@/lib/rpc";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { RpcForm } from "@/lib/rpc-form";
import { toast } from "@/lib/toast";
import { ensureQuery } from "@/lib/query";
import { refreshDirectory } from "@/lib/refresh-directory";

export const Route = createFileRoute("/_app/super-groups/$id")({
  loader: ({ context: { queryClient }, params, ...load }) =>
    ensureQuery(queryClient, load, SuperGroupsService.method.getSuperGroup, { id: params.id }),
  component: SuperGroupPage,
  errorComponent: SuperGroupError,
});

function SuperGroupPage() {
  const { id } = Route.useParams();
  const { data } = useSuspenseQuery(superGroupQuery(id));
  const filters = useLocation({ select: (location) => location.state.groupFilters });
  const { admin } = data;
  const terms = yearbookTerms(data);
  const superGroup = present(data.superGroup);
  const old = isAlumni(superGroup.type);
  const related = data.alumniOf
    ? [data.alumniOf]
    : data.alumni.map((entry) => present(entry.superGroup));

  return (
    <Page
      width="narrow"
      back={{ to: "/groups", label: "Groups", search: { ...filters } }}
      title={<GroupName name={superGroup.prettyName} />}
      titleId="sg-name"
      description={
        superGroup.enDescription || related.length ? (
          <>
            {superGroup.enDescription ? (
              <p className="max-w-prose">{superGroup.enDescription}</p>
            ) : null}
            {related.length > 0 ? (
              <div className="flex flex-wrap items-baseline gap-x-1.5">
                <span>
                  {data.alumniOf
                    ? "Alumni of"
                    : related.length > 1
                      ? "Alumni groups"
                      : "Alumni group"}
                </span>
                {related.map((other) => (
                  <Link
                    key={other.id}
                    to="/super-groups/$id"
                    params={{ id: other.id }}
                    state={{ groupFilters: filters ?? {} }}
                    className="inline-flex min-h-6 max-w-full items-center font-semibold text-primary-text hover:underline"
                  >
                    <GroupName name={other.prettyName} />
                  </Link>
                ))}
              </div>
            ) : null}
          </>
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

      {terms.length > 1 ? <YearNavigation terms={terms} /> : null}

      {terms.length > 0 ? (
        <div className="flex flex-col">
          {terms.map(({ group, archive, label, members }) => (
            <section
              key={group.id}
              id={`g-${group.id}`}
              aria-label={group.prettyName}
              tabIndex={-1}
              className="flex scroll-mt-14 flex-col gap-2 py-4 not-first:border-t first:pt-0"
            >
              <div className="flex flex-wrap items-center gap-x-3 gap-y-2">
                <GroupAvatar
                  groupId={group.id}
                  avatarVersion={group.avatarVersion}
                  size={40}
                  lazy
                />
                <h3 className="min-w-0 flex-1 text-heading wrap-break-word tabular-nums">
                  <Link
                    to="/groups/$id"
                    params={{ id: group.id }}
                    className="hover:text-primary-text hover:underline"
                  >
                    <GroupName name={label} />
                  </Link>
                </h3>
                {archive && data.alumni.length > 1 ? (
                  <Link
                    to="/super-groups/$id"
                    params={{ id: archive.id }}
                    state={{ groupFilters: filters ?? {} }}
                    className="inline-flex min-h-6 max-w-full items-center text-meta font-medium text-primary-text hover:underline"
                  >
                    <GroupName name={archive.prettyName} />
                  </Link>
                ) : null}
                <MemberCount count={members.length} />
                {admin ? (
                  <Button asChild variant="secondary" size="sm">
                    <Link to="/groups/$id" params={{ id: group.id }}>
                      Edit group
                    </Link>
                  </Button>
                ) : null}
              </div>
              {group.bannerVersion ? (
                <GroupBanner
                  groupId={group.id}
                  bannerVersion={group.bannerVersion}
                  old={old || !!archive}
                  lazy
                  className="h-20 sm:h-28"
                />
              ) : null}
              {members.length > 0 ? <MemberGrid members={members} /> : null}
            </section>
          ))}
        </div>
      ) : (
        <p className="text-muted-foreground">{superGroup.prettyName} has no groups yet.</p>
      )}
    </Page>
  );
}

function YearNavigation({ terms }: { terms: ReturnType<typeof yearbookTerms> }) {
  const compact = terms.length > 5 || terms.some(({ label }) => label.length > 9);
  return (
    <nav
      aria-label="Jump to year"
      className="sticky top-header z-10 -my-2 flex min-w-0 bg-background/95 py-2 backdrop-blur"
    >
      {compact ? (
        <NativeSelect
          aria-label="Choose a year"
          value=""
          onChange={(event) => {
            const target = document.getElementById(event.currentTarget.value);
            if (!target) return;
            window.location.hash = target.id;
            target.focus({ preventScroll: true });
            target.scrollIntoView({ block: "start" });
          }}
        >
          <NativeSelectOption value="" disabled>
            Jump to year
          </NativeSelectOption>
          {terms.map(({ group, label }) => (
            <NativeSelectOption key={group.id} value={"g-" + group.id}>
              {label}
            </NativeSelectOption>
          ))}
        </NativeSelect>
      ) : (
        <ul className="flex max-w-full gap-0.5 overflow-x-auto rounded-lg border bg-muted p-1">
          {terms.map(({ group, label }) => (
            <li key={group.id}>
              <a
                href={"#g-" + group.id}
                className="inline-flex min-h-9 items-center rounded-md px-2.5 text-sm font-semibold text-primary-text tabular-nums transition-colors hover:bg-card hover:underline sm:min-h-8"
              >
                {label}
              </a>
            </li>
          ))}
        </ul>
      )}
    </nav>
  );
}

function yearbookTerms(data: GetSuperGroupResponse) {
  const own = data.groups.map((group) => ({ group, archive: undefined }));
  const linked = data.alumni.flatMap((entry) =>
    entry.groups.map((group) => ({ group, archive: present(entry.superGroup) })),
  );
  const terms = [...own, ...linked];
  terms.sort((a, b) => a.group.position - b.group.position);
  const years = new Set<string>();
  const repeated = new Set<string>();
  for (const { group } of terms) {
    const year = period(group);
    if (years.has(year)) repeated.add(year);
    years.add(year);
  }
  const occurrences = new Map<string, number>();
  return terms.map((term) => {
    const year = period(term.group);
    const name =
      repeated.has(year) && term.group.prettyName !== year
        ? [year, term.group.prettyName].join(" · ")
        : year;
    const count = (occurrences.get(name) ?? 0) + 1;
    occurrences.set(name, count);
    return {
      ...term,
      members: postsBy(term.group.members, (member) => member.userId),
      label: count === 1 ? name : `${name} (${count})`,
    };
  });
}

function period(group: YearbookGroup) {
  if (group.yearStart === undefined) return group.yearsOrName;
  return group.yearEnd === undefined
    ? String(group.yearStart)
    : [group.yearStart, group.yearEnd].join("–");
}

function MemberCount({ count }: { count: number }) {
  return (
    <span className="text-meta text-muted-foreground tabular-nums">
      {count} {count === 1 ? "member" : "members"}
    </span>
  );
}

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
    await refreshDirectory(queryClient, "none");
    await queryClient.query(groupsOverviewQuery()).catch(() => undefined);
    await leadTo(() => navigate({ to: "/groups" }));
  }

  return (
    <BusyScope>
      <Card>
        <CardHeader>
          <CardTitle>Super group details</CardTitle>
        </CardHeader>
        <CardContent>
          <KeyValue>
            <KeyValueRow name="Name">{admin?.name}</KeyValueRow>
            <KeyValueRow name="Pretty name">{superGroup.prettyName}</KeyValueRow>
            {admin?.svDescription.trim() ? (
              <KeyValueRow name="Swedish description">{admin.svDescription}</KeyValueRow>
            ) : null}
            {superGroup.enDescription.trim() ? (
              <KeyValueRow name="English description">{superGroup.enDescription}</KeyValueRow>
            ) : null}
            <KeyValueRow name="Type">
              <Link to="/types/$type" params={{ type: superGroup.type }} className="link">
                {superGroup.type}
              </Link>
            </KeyValueRow>
          </KeyValue>
          <GroupTechnicalDetails value={superGroup.id} label="Super group ID" />
        </CardContent>
        <CardFooter>
          <Button variant="secondary" onClick={onEdit}>
            Edit
          </Button>
          {groups.length === 0 ? (
            <ConfirmButton
              title="Delete the super group?"
              description="Are you sure you want to delete this super group?"
              confirm="Delete"
              action={deleteSuperGroup}
            >
              Delete
            </ConfirmButton>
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
  const [version] = useState(admin?.version ?? 0);
  const [loadedAlumniOf] = useState(data.alumniOf?.id ?? "");
  const [state, setState] = useState<SuperGroupFormState>(() => ({
    name: admin?.name ?? "",
    prettyName: superGroup.prettyName,
    svDescription: admin?.svDescription ?? "",
    enDescription: superGroup.enDescription,
    type: superGroup.type,
    alumniOf: loadedAlumniOf,
  }));
  const errors = fieldErrors<keyof SuperGroupFormState>(update.error);

  async function save() {
    await update.mutateAsync({
      id: superGroup.id,
      version,
      superGroup: superGroupEdit(state, loadedAlumniOf),
    });
    await refreshDirectory(queryClient);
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
              id={superGroup.id}
              state={state}
              onChange={(change) => {
                setState((current) => ({ ...current, ...change }));
              }}
              types={admin?.types ?? []}
              errors={errors}
            />
            {data.alumni.length && isAlumni(state.type) ? (
              <p role="status" className="text-sm text-muted-foreground">
                Saving this type removes links from{" "}
                {data.alumni.map((entry) => present(entry.superGroup).prettyName).join(", ")}. Past
                rosters will stay with those groups.
              </p>
            ) : null}
            {data.alumniOf && !isAlumni(state.type) ? (
              <p role="status" className="text-sm text-muted-foreground">
                Saving this type removes the link to {data.alumniOf.prettyName}. Rosters will stay
                here.
              </p>
            ) : null}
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
  return (
    <NotFoundOr error={error} back={{ to: "/groups", label: "Go to all super groups" }}>
      This group could not be found.
    </NotFoundOr>
  );
}
