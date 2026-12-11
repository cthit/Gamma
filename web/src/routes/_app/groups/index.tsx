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
import { Section } from "@/components/section";
import { SearchInput, SegmentedNav, segmentClass, Toolbar } from "@/components/toolbar";
import { Button } from "@/components/ui/button";
import type { OverviewSuperGroup } from "@/gen/gamma/web/v1/groups_pb";
import { groupAvatarUrl, groupBannerUrl, superGroupBannerUrl } from "@/lib/images";
import { matches } from "@/lib/search-index";
import { useSession } from "@/lib/session";
import { cn } from "@/lib/utils";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/groups/")({
  validateSearch: (search: Record<string, unknown>): { type?: string } =>
    typeof search["type"] === "string" && search["type"] ? { type: search["type"] } : {},
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, GroupsService.method.getGroupsOverview, {}),
  component: GroupsPage,
});

/**
 * Groups and super groups on one page: a card per super group with the banner and people of its
 * newest group, in a section per type. Alumni come last, faded. The tabs show one type; the search
 * finds super groups by name or by the people in them.
 */
function GroupsPage() {
  const { type } = Route.useSearch();
  const { data } = useSuspenseQuery(groupsOverviewQuery());
  const admin = useSession().user?.admin ?? false;
  const [query, setQuery] = useState("");

  const shown = data.superGroups.filter(
    (superGroup) =>
      (!type || superGroup.type === type) &&
      (!query.trim() ||
        matches(
          query,
          `${superGroup.prettyName} ${superGroup.latest?.people.map((person) => person.nick).join(" ") ?? ""}`,
        )),
  );
  // A section per type, in the order Gamma gives the types (board first, alumni last), and any
  // type Gamma left out after them.
  const known = new Set(data.types.map((tab) => tab.type));
  const tabs: { type: string; label: string }[] = [
    ...data.types,
    ...[...new Set(shown.map((superGroup) => superGroup.type))]
      .filter((other) => !known.has(other))
      .map((other) => ({ type: other, label: other })),
  ];
  const sections = tabs
    .map((tab) => ({ tab, groups: shown.filter((superGroup) => superGroup.type === tab.type) }))
    .filter((section) => section.groups.length > 0);
  return (
    <Page
      title="Groups"
      titleId="page-title"
      actions={
        admin ? (
          <>
            <Button asChild variant="secondary">
              <Link to="/super-groups/create">
                <Plus aria-hidden />
                New super group
              </Link>
            </Button>
            <Button asChild variant="secondary">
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
              placeholder="Search groups"
              value={query}
              onChange={(event) => {
                setQuery(event.currentTarget.value);
              }}
            />
          }
        >
          <SegmentedNav label="Types">
            <TypeTab label="All" active={!type} />
            {data.types.map((tab) => (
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
      {sections.length > 0 ? (
        <div className="flex flex-col gap-10">
          {sections.map((section) => (
            <Section
              key={section.tab.type}
              title={section.tab.label}
              titleId={`type-${section.tab.type}`}
              level={3}
            >
              <CardGrid
                superGroups={section.groups}
                labelledBy={`type-${section.tab.type}`}
                old={isAlumni(section.tab.type)}
              />
            </Section>
          ))}
        </div>
      ) : (
        <EmptyState icon={SearchX} titleAs="p">
          <p>
            {query.trim() ? `No groups match “${query.trim()}”.` : "There are no groups here yet."}
          </p>
        </EmptyState>
      )}
    </Page>
  );
}

function TypeTab({ type, label, active }: { type?: string; label: string; active: boolean }) {
  return (
    <li>
      <Link
        to="/groups"
        search={type ? { type } : {}}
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

/**
 * The same number of columns in every section: one on the narrowest phones, two on phones, up to
 * four on wide screens.
 */
function CardGrid({
  superGroups,
  labelledBy,
  old,
}: {
  superGroups: OverviewSuperGroup[];
  labelledBy: string;
  old: boolean;
}) {
  return (
    <ul
      aria-labelledby={labelledBy}
      className="grid grid-cols-1 gap-3 min-[22.5rem]:grid-cols-2 sm:gap-4 lg:grid-cols-3 2xl:grid-cols-4"
    >
      {superGroups.map((superGroup) => (
        <SuperGroupCard key={superGroup.id} superGroup={superGroup} old={old} />
      ))}
    </ul>
  );
}

function SuperGroupCard({ superGroup, old }: { superGroup: OverviewSuperGroup; old: boolean }) {
  const latest = superGroup.latest;
  return (
    <li className="group relative flex min-w-0 flex-col overflow-hidden rounded-lg border bg-card shadow-card transition-[border-color,box-shadow] duration-150 hover:border-border-strong hover:shadow-raised">
      <img
        src={
          latest
            ? groupBannerUrl(latest.id, latest.bannerVersion)
            : superGroupBannerUrl(superGroup.id)
        }
        alt=""
        width={800}
        height={360}
        loading="lazy"
        decoding="async"
        className={cn("aspect-[20/9] w-full bg-muted object-cover", old && fadedImage)}
      />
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
        <h4 className="text-body font-semibold break-words hyphens-auto sm:text-heading">
          <Link
            to="/super-groups/$id"
            params={{ id: superGroup.id }}
            className="rounded-xs group-hover:text-primary-text after:absolute after:inset-0 after:z-[1] after:content-['']"
          >
            {superGroup.prettyName}
          </Link>
        </h4>
        {latest && latest.people.length > 0 ? (
          <ul className="relative z-[2] flex flex-wrap text-meta text-muted-foreground">
            {latest.people.map((person, i) => (
              <li key={person.id} className="inline-flex items-center">
                <Link
                  to="/users/$id"
                  params={{ id: person.id }}
                  className="inline-flex min-h-6 items-center hover:text-primary-text hover:underline"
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
