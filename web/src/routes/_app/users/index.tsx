import { useSuspenseQuery } from "@connectrpc/connect-query";
import { ensureQuery } from "@/lib/query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { Plus, SearchX } from "lucide-react";
import { useState } from "react";
import { EmptyState } from "@/components/empty-state";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { SearchInput, Toolbar } from "@/components/toolbar";
import { PeopleService, type ListedPerson } from "@/gen/gamma/web/v1/people_pb";
import { SearchForm } from "@/lib/forms";
import { userAvatarUrl } from "@/lib/images";
import { matches } from "@/lib/search-index";
import { useSession } from "@/lib/session";

export const Route = createFileRoute("/_app/users/")({
  // ?q= keeps the search, so it survives a reload and can be shared.
  validateSearch: (search: Record<string, unknown>): { q?: string } =>
    typeof search["q"] === "string" && search["q"].trim() ? { q: search["q"] } : {},
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, PeopleService.method.listPeople, {}),
  component: People,
});

/** Every word must start a word of the name or nick, or be part of the cid. */
function matchesPerson(query: string, person: ListedPerson) {
  return matches(query, `${person.firstName} ${person.lastName} ${person.nick}`, person.cid);
}

function People() {
  const { people } = useSuspenseQuery(PeopleService.method.listPeople, {}).data;
  const { user } = useSession();
  const navigate = Route.useNavigate();
  const [query, setQuery] = useState(Route.useSearch().q ?? "");
  const shown = people.filter((person) => matchesPerson(query, person));

  function search(value: string) {
    setQuery(value);
    void navigate({ search: value.trim() ? { q: value.trim() } : {}, replace: true });
  }

  return (
    <Page
      title="People"
      actions={
        user?.admin ? (
          <Button asChild variant="secondary">
            <Link to="/users/create">
              <Plus aria-hidden />
              Create user
            </Link>
          </Button>
        ) : null
      }
      toolbar={
        <Toolbar>
          <SearchForm className="w-full sm:w-96">
            <SearchInput
              name="q"
              value={query}
              onChange={(event) => {
                search(event.target.value);
              }}
              aria-label="Search people by name, nick or cid"
              placeholder="Name, nick or cid"
              className="sm:w-full"
            />
          </SearchForm>
        </Toolbar>
      }
    >
      <ul
        aria-label="People"
        className="grid grid-cols-1 gap-x-4 gap-y-1 sm:grid-cols-2 xl:grid-cols-3"
      >
        {shown.map((person) => (
          <PersonRow key={person.id} person={person} />
        ))}
      </ul>
      {shown.length === 0 ? (
        <EmptyState icon={SearchX} titleAs="p">
          <p>No one matches your search.</p>
        </EmptyState>
      ) : null}
    </Page>
  );
}

function PersonRow({ person }: { person: ListedPerson }) {
  return (
    <li className="group relative flex min-w-0 items-center gap-3 rounded-lg p-2.5 transition-colors duration-150 hover:bg-hover">
      <img
        src={userAvatarUrl(person.id, person.avatarVersion)}
        alt=""
        width={48}
        height={48}
        loading="lazy"
        className="size-12 shrink-0 rounded-full bg-muted object-cover"
      />
      <div className="grid min-w-0">
        <Link
          to="/users/$id"
          params={{ id: person.id }}
          className="truncate rounded-xs font-semibold group-hover:text-primary-text after:absolute after:inset-0 after:rounded-lg after:content-['']"
        >
          {person.firstName} {person.lastName}
        </Link>
        <span className="truncate text-meta text-muted-foreground">
          <span>{person.nick}</span>
          <span className="mono ml-2">{person.cid}</span>
        </span>
        {person.currentSuperGroups.length > 0 ? (
          <span className="relative z-10 flex flex-wrap gap-x-3 text-meta font-medium">
            {person.currentSuperGroups.map((superGroup) => (
              <Link
                key={superGroup.id}
                to="/super-groups/$id"
                params={{ id: superGroup.id }}
                className="inline-flex min-h-6 items-center text-primary-text hover:underline"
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
