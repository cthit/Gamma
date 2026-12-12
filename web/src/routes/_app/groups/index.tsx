import { groupFilters } from "@/lib/directory";
import { GroupCover } from "@/components/directory-images";
import { useSuspenseQuery } from "@tanstack/react-query";
import { GroupsService } from "@/gen/gamma/web/v1/groups_pb";
import { createFileRoute, Link } from "@tanstack/react-router";
import { Plus, SearchX } from "lucide-react";
import { useState } from "react";
import { EmptyState } from "@/components/empty-state";
import { groupsOverviewQuery } from "@/components/groups/queries";
import { isAlumni } from "@/components/groups/alumni";
import { fadedImage } from "@/components/groups/yearbook";
import { Page } from "@/components/page";
import { SearchInput, SegmentedNav, segmentClass, Toolbar } from "@/components/toolbar";
import { Button } from "@/components/ui/button";
import type { OverviewSuperGroup } from "@/gen/gamma/web/v1/groups_pb";
import { groupAvatarUrl } from "@/lib/images";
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
      description="Open a group to see current members and past years."
      actions={
        admin ? (
          <>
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
          <SegmentedNav label="Types" className="[&>ul]:max-w-full [&>ul]:flex-wrap">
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
          className="grid grid-cols-1 gap-3 min-[22.5rem]:grid-cols-2 sm:gap-4 lg:grid-cols-3 2xl:grid-cols-4"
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
        // The tab of the type shown is the current page; TanStack Router marks it the same way.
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
    <li className="group relative flex min-w-0 flex-col overflow-hidden rounded-lg border bg-card shadow-card transition-[border-color,box-shadow] duration-150 hover:border-border-strong hover:shadow-raised">
      {latest ? (
        <GroupCover
          id={latest.id}
          version={latest.bannerVersion}
          lazy
          className={cn("aspect-[3/1] w-full", old && fadedImage)}
        />
      ) : (
        <div aria-hidden className="aspect-[3/1] w-full bg-muted" />
      )}
      <div className="flex min-w-0 flex-col gap-1 px-3 pb-3 sm:px-4 sm:pb-4">
        {latest ? (
          <img
            src={groupAvatarUrl(latest.id, latest.avatarVersion)}
            alt=""
            width={48}
            height={48}
            loading="lazy"
            decoding="async"
            className="relative -mt-6 mb-1 size-12 rounded-full border-2 border-card bg-muted object-cover"
          />
        ) : (
          <div className="mt-3" />
        )}
        <div className="flex flex-wrap items-baseline justify-between gap-x-2 gap-y-0.5">
          <h3 className="text-body font-semibold break-words hyphens-auto sm:text-heading">
            <Link
              to="/super-groups/$id"
              params={{ id: superGroup.id }}
              state={{ groupFilters: filters }}
              className="rounded-xs group-hover:text-primary-text after:absolute after:inset-0 after:z-[1] after:content-['']"
            >
              {superGroup.prettyName}
            </Link>
          </h3>
          <span className="text-xs font-medium wrap-anywhere text-muted-foreground">{label}</span>
        </div>
        {latest && latest.people.length > 0 ? (
          <ul className="pointer-events-none relative z-[2] flex flex-wrap text-meta text-muted-foreground">
            {latest.people.map((person, i) => (
              <li key={person.id} className="inline-flex max-w-full items-center">
                <Link
                  to="/users/$id"
                  params={{ id: person.id }}
                  className="pointer-events-auto inline-flex min-h-6 items-center wrap-anywhere hover:text-primary-text hover:underline"
                >
                  {person.nick}
                </Link>
                {i < latest.people.length - 1 ? <span aria-hidden>,&nbsp;</span> : null}
              </li>
            ))}
          </ul>
        ) : null}
      </div>
    </li>
  );
}
