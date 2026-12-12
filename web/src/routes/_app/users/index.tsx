import { peopleFilters, type PeopleFilters } from "@/lib/directory";
import { PersonAvatar } from "@/components/directory-images";
import { useSuspenseQuery } from "@connectrpc/connect-query";
import { ensureQuery } from "@/lib/query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { Plus, SearchX, X } from "lucide-react";
import { useMemo, useRef, useState } from "react";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { EmptyState } from "@/components/empty-state";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { SearchInput } from "@/components/toolbar";
import { PeopleService, type ListedPerson } from "@/gen/gamma/web/v1/people_pb";
import { SearchForm } from "@/lib/forms";
import { matches } from "@/lib/search-index";
import { useSession } from "@/lib/session";

export const Route = createFileRoute("/_app/users/")({
  validateSearch: peopleFilters,
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, PeopleService.method.listPeople, {}),
  component: People,
});

function People() {
  const { people } = useSuspenseQuery(PeopleService.method.listPeople, {}).data;
  const { user } = useSession();
  const navigate = Route.useNavigate();
  const filters = Route.useSearch();
  const [query, setQuery] = useState(filters.q ?? "");
  const inputRef = useRef<HTMLInputElement>(null);
  const groups = useMemo(() => {
    const names = new Map<string, string>();
    for (const person of people) {
      for (const group of person.currentSuperGroups) names.set(group.id, group.name);
    }
    return [...names].sort((a, b) => a[1].localeCompare(b[1], "sv"));
  }, [people]);

  const { group, sort } = filters;
  const shown = people.filter(
    (person) =>
      (!group || person.currentSuperGroups.some((entry) => entry.id === group)) &&
      matches(
        query,
        [
          person.firstName,
          person.lastName,
          person.nick,
          ...person.currentSuperGroups.map((entry) => entry.name),
        ].join(" "),
        person.cid,
      ),
  );
  if (sort) {
    shown.sort((a, b) => a[sort].localeCompare(b[sort], "sv", { sensitivity: "base" }));
  }

  function apply(value: string, change: { group?: string; sort?: string } = {}) {
    setQuery(value);
    void navigate({
      resetScroll: false,
      search: peopleFilters({ ...filters, ...change, q: value }),
      replace: true,
    });
  }

  function clear() {
    apply("");
    inputRef.current?.focus();
  }

  return (
    <Page
      title="People"
      actions={
        user?.admin ? (
          <Button asChild>
            <Link to="/users/create">
              <Plus aria-hidden />
              Create user
            </Link>
          </Button>
        ) : null
      }
      description={
        <span role="status" aria-atomic="true" className="tabular-nums">
          {shown.length === people.length
            ? people.length === 1
              ? "1 person"
              : String(people.length) + " people"
            : String(shown.length) + " of " + String(people.length) + " people"}
        </span>
      }
      toolbar={
        <div className="flex min-w-0 flex-col gap-2 sm:flex-row sm:items-center sm:gap-3">
          <SearchForm className="relative w-full min-w-0 sm:max-w-md">
            <SearchInput
              ref={inputRef}
              name="q"
              customClear
              value={query}
              onChange={(event) => {
                apply(event.target.value);
              }}
              aria-label="Search people by name, nick, CID or group"
              placeholder="Name, nick, CID or group"
              className="sm:w-full"
            />
            {query ? (
              <Button
                variant="ghost"
                size="icon-sm"
                className="absolute inset-y-0 right-0 my-auto text-muted-foreground sm:right-1"
                aria-label="Clear people search"
                onClick={clear}
              >
                <X aria-hidden />
              </Button>
            ) : null}
          </SearchForm>
          <div className="ml-auto grid w-full min-w-0 grid-cols-2 gap-2 sm:max-w-[22rem] sm:gap-3">
            <NativeSelect
              aria-label="Filter by current group"
              value={group ?? ""}
              onChange={(event) => {
                apply(query, { group: event.currentTarget.value });
              }}
            >
              <NativeSelectOption value="">All groups</NativeSelectOption>
              {group && !groups.some(([id]) => id === group) ? (
                <NativeSelectOption value={group}>Unknown group</NativeSelectOption>
              ) : null}
              {groups.map(([id, name]) => (
                <NativeSelectOption key={id} value={id}>
                  {name}
                </NativeSelectOption>
              ))}
            </NativeSelect>
            <NativeSelect
              aria-label="Sort people by"
              value={sort ?? "nick"}
              onChange={(event) => {
                apply(query, { sort: event.currentTarget.value });
              }}
            >
              <NativeSelectOption value="nick">By nick</NativeSelectOption>
              <NativeSelectOption value="firstName">By first name</NativeSelectOption>
              <NativeSelectOption value="lastName">By last name</NativeSelectOption>
            </NativeSelect>
          </div>
        </div>
      }
    >
      <ul
        aria-label="People"
        className="grid grid-cols-1 gap-2 sm:grid-cols-2 sm:gap-3 xl:grid-cols-3"
      >
        {shown.map((person) => (
          <PersonRow key={person.id} person={person} filters={filters} />
        ))}
      </ul>
      {shown.length === 0 ? (
        <EmptyState
          icon={SearchX}
          titleAs="p"
          action={
            (query || group) && (
              <Button
                variant="secondary"
                onClick={() => {
                  apply("", { group: "" });
                  inputRef.current?.focus();
                }}
              >
                {group ? "Clear filters" : "Clear search"}
              </Button>
            )
          }
        >
          <p>No one matches your search.</p>
        </EmptyState>
      ) : null}
    </Page>
  );
}

function PersonRow({ person, filters }: { person: ListedPerson; filters: PeopleFilters }) {
  return (
    <li className="group relative flex min-w-0 items-center gap-3.5 rounded-lg border bg-card p-3 shadow-card transition-[border-color,box-shadow] duration-150 focus-within:border-primary hover:border-primary/40 hover:shadow-raised sm:p-4">
      <PersonAvatar
        id={person.id}
        version={person.avatarVersion}
        name={[person.firstName, person.lastName].join(" ")}
        size={48}
        lazy
      />
      <div className="grid min-w-0 flex-1 gap-0.5">
        <Link
          to="/users/$id"
          params={{ id: person.id }}
          state={{ peopleFilters: filters }}
          className="wrap-anywhere rounded-xs font-semibold group-hover:text-primary-text after:absolute after:inset-0 after:rounded-lg after:content-['']"
        >
          {person.firstName} {person.lastName}
        </Link>
        <span className="flex flex-wrap items-baseline gap-x-2 text-meta wrap-anywhere text-muted-foreground">
          <span>{person.nick}</span>
          <span className="mono">{person.cid}</span>
        </span>
        {person.currentSuperGroups.length > 0 ? (
          <span className="pointer-events-none relative z-10 mt-1 flex flex-wrap gap-1 text-xs font-medium">
            {person.currentSuperGroups.map((superGroup) => (
              <Link
                key={superGroup.id}
                to="/super-groups/$id"
                params={{ id: superGroup.id }}
                className="pointer-events-auto inline-flex min-h-6 items-center rounded-md bg-primary-soft px-2 wrap-anywhere text-primary-text hover:underline"
              >
                {superGroup.name}
              </Link>
            ))}
          </span>
        ) : null}
      </div>
    </li>
  );
}
