import { GroupName } from "@/components/groups/group-name";
import { DirectoryPreview } from "@/components/directory-preview";
import { groupFilters } from "@/lib/directory";
import { GroupCover } from "@/components/directory-images";
import { useQuery, useSuspenseQuery } from "@tanstack/react-query";
import { GroupsService } from "@/gen/gamma/web/v1/groups_pb";
import { createFileRoute, Link } from "@tanstack/react-router";
import { Link2, Plus, SearchX } from "lucide-react";
import { useState } from "react";
import { EmptyState } from "@/components/empty-state";
import { alumniLinksQuery, groupsOverviewQuery } from "@/components/groups/queries";
import { hasPendingSuggestion, isAlumni } from "@/components/groups/alumni";
import { fadedImage, GroupAvatar } from "@/components/groups/yearbook";
import { Page } from "@/components/page";
import { SearchInput, SegmentedNav, segmentClass, Toolbar } from "@/components/toolbar";
import { Button } from "@/components/ui/button";
import type { OverviewSuperGroup } from "@/gen/gamma/web/v1/groups_pb";
import { matches } from "@/lib/search-index";
import { useSession } from "@/lib/session";
import { cn } from "@/lib/utils";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/groups/")({
  validateSearch: groupFilters,
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, GroupsService.method.getGroupsOverview, {}),
  component: GroupsPage,
});

function GroupsPage() {
  const { type, q } = Route.useSearch();
  const navigate = Route.useNavigate();
  const { data } = useSuspenseQuery(groupsOverviewQuery());
  const admin = useSession().user?.admin ?? false;
  const { data: count = 0 } = useQuery({
    ...alumniLinksQuery(),
    enabled: admin,
    select: ({ links }) => links.filter(hasPendingSuggestion).length,
  });
  const suggestions = count === 1 ? "1 suggested link" : `${count} suggested links`;
  const [query, setQuery] = useState(q ?? "");
  function search(value: string) {
    setQuery(value);
    void navigate({ search: groupFilters({ q: value, type }), replace: true, resetScroll: false });
  }

  const shown = data.superGroups.filter(
    (superGroup) =>
      (!type || superGroup.type === type) &&
      (!query.trim() ||
        matches(
          query,
          `${superGroup.prettyName} ${superGroup.latest?.people.map((person) => person.nick).join(" ") ?? ""}`,
        )),
  );
  const known = new Set(data.types.map((tab) => tab.type));
  const tabs: { type: string; label: string }[] = [
    ...data.types,
    ...[...new Set(shown.map((superGroup) => superGroup.type))]
      .filter((other) => !known.has(other))
      .map((other) => ({ type: other, label: other })),
  ];
  const cards = tabs.flatMap((tab) =>
    shown.filter((group) => group.type === tab.type).map((group) => ({ group, label: tab.label })),
  );
  return (
    <Page
      title="Groups"
      titleId="page-title"
      description={
        <span className="hidden sm:inline">
          Open a group to see current members and past years.
        </span>
      }
      actions={
        admin ? (
          <>
            <Button asChild variant="secondary">
              <Link
                to="/groups/alumni-links"
                aria-description={count > 0 ? suggestions : undefined}
                title={count > 0 ? suggestions : undefined}
                state={{ groupFilters: groupFilters({ q: query, type }) }}
              >
                <span aria-hidden className="inline-flex min-w-5 items-center justify-center">
                  {count > 0 ? (
                    <span className="inline-flex h-5 min-w-5 items-center justify-center rounded-full bg-primary-soft px-1 text-xs font-semibold text-primary-text">
                      {count}
                    </span>
                  ) : (
                    <Link2 />
                  )}
                </span>
                Alumni links
              </Link>
            </Button>
            <Button asChild variant="secondary">
              <Link to="/super-groups/create">
                <Plus aria-hidden />
                New super group
              </Link>
            </Button>
            <Button asChild>
              <Link to="/groups/create">
                <Plus aria-hidden />
                New group
              </Link>
            </Button>
          </>
        ) : null
      }
      toolbar={
        <Toolbar
          actions={
            <SearchInput
              aria-label="Search groups"
              placeholder="Group name or member nick"
              value={query}
              onChange={(event) => {
                search(event.currentTarget.value);
              }}
            />
          }
        >
          <SegmentedNav
            label="Types"
            className="[&>ul]:max-w-full [&>ul]:flex-wrap max-sm:[&_a]:min-h-9 max-sm:[&_a]:px-2.5"
          >
            <TypeTab label="All" active={!type} />
            {tabs.map((tab) => (
              <TypeTab
                key={tab.type}
                type={tab.type}
                label={tab.label}
                active={tab.type === type}
              />
            ))}
          </SegmentedNav>
        </Toolbar>
      }
    >
      {cards.length > 0 ? (
        <ul
          aria-labelledby="page-title"
          className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,17rem),1fr))] gap-2.5"
        >
          {cards.map(({ group, label }) => (
            <SuperGroupCard key={group.id} superGroup={group} label={label} />
          ))}
        </ul>
      ) : (
        <EmptyState
          icon={SearchX}
          titleAs="p"
          action={
            query.trim() ? (
              <Button
                variant="secondary"
                onClick={() => {
                  search("");
                }}
              >
                Clear search
              </Button>
            ) : type ? (
              <Button asChild variant="secondary">
                <Link to="/groups" search={{}}>
                  Show all groups
                </Link>
              </Button>
            ) : null
          }
        >
          <p>{query.trim() ? "No groups match your search." : "There are no groups here yet."}</p>
        </EmptyState>
      )}
    </Page>
  );
}

function TypeTab({ type, label, active }: { type?: string; label: string; active: boolean }) {
  const { q } = Route.useSearch();
  return (
    <li>
      <Link
        to="/groups"
        search={groupFilters({ type, q })}
        activeOptions={{ exact: true, includeSearch: true }}
        aria-current={active ? "page" : undefined}
        className={segmentClass}
      >
        {label}
      </Link>
    </li>
  );
}

function SuperGroupCard({ superGroup, label }: { superGroup: OverviewSuperGroup; label: string }) {
  const old = isAlumni(superGroup.type);
  const filters = Route.useSearch();
  const latest = superGroup.latest;
  return (
    <li className="group relative grid min-w-0 grid-cols-[3.5rem_minmax(0,1fr)] items-center gap-3 overflow-hidden rounded-lg border bg-card p-2.5 shadow-card transition-[border-color,box-shadow] duration-150 hover:border-primary/40 hover:shadow-raised sm:flex sm:flex-col sm:items-stretch sm:gap-0 sm:p-0">
      <div className="relative">
        {latest ? (
          <>
            <GroupCover
              id={latest.id}
              version={latest.bannerVersion}
              lazy
              className={cn("h-14 w-full rounded-md sm:h-16 sm:rounded-none", old && fadedImage)}
            />
            <GroupAvatar
              groupId={latest.id}
              avatarVersion={latest.avatarVersion}
              size={40}
              lazy
              className="absolute -bottom-1 -right-1 size-8 border-2 border-card sm:-bottom-5 sm:left-3 sm:size-10"
            />
          </>
        ) : (
          <div aria-hidden className="h-14 w-full rounded-md bg-muted sm:h-16 sm:rounded-none" />
        )}
      </div>
      <div className="flex min-w-0 flex-col gap-0.5 sm:gap-1 sm:px-3 sm:pb-2.5 sm:pt-1">
        <span className="min-w-0 truncate text-xs font-medium text-muted-foreground sm:ml-11 sm:text-right">
          {label}
        </span>
        <h3 className="min-w-0 text-base leading-6 font-semibold wrap-break-word">
          <Link
            to="/super-groups/$id"
            params={{ id: superGroup.id }}
            state={{ groupFilters: filters }}
            className="rounded-xs group-hover:text-primary-text after:absolute after:inset-0 after:z-[1] after:content-['']"
          >
            <GroupName name={superGroup.prettyName} />
          </Link>
        </h3>
        {latest ? (
          <DirectoryPreview
            kind="members"
            owner={superGroup.prettyName}
            entries={latest.people.map((person) => ({ id: person.id, name: person.nick }))}
            query={filters.q ?? ""}
          />
        ) : null}
      </div>
    </li>
  );
}
