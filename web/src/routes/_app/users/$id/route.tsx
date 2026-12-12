import { GroupName } from "@/components/groups/group-name";
import { useDirectoryList } from "@/components/use-directory-list";
import { PersonAvatar, GroupCover } from "@/components/directory-images";
import { Code } from "@connectrpc/connect";
import { useSuspenseQuery } from "@connectrpc/connect-query";
import { ensureQuery } from "@/lib/query";
import { createFileRoute, Link, linkOptions, Outlet, useLocation } from "@tanstack/react-router";
import { MessagePage } from "@/components/error-pages";
import { Page } from "@/components/page";
import { Section } from "@/components/section";
import { SignInMethodsCard } from "@/components/people/sign-in-methods-card";
import { PeopleService, type GetPersonResponse } from "@/gen/gamma/web/v1/people_pb";
import { hasCode } from "@/lib/rpc";
import { loadSession, useSession } from "@/lib/session";
import { cn } from "@/lib/utils";
import { RouteError } from "@/components/route-error";

export const Route = createFileRoute("/_app/users/$id")({
  loader: async ({ context, params, ...load }) => {
    const { user } = await loadSession(context.queryClient, load);
    await Promise.all([
      ensureQuery(context.queryClient, load, PeopleService.method.getPerson, { id: params.id }),
      user?.admin
        ? ensureQuery(context.queryClient, load, PeopleService.method.getUserAccount, {
            id: params.id,
          })
        : null,
    ]);
  },
  component: Person,
  errorComponent: PersonError,
});

function PersonError({ error }: { error: unknown }) {
  const { id } = Route.useParams();
  if (hasCode(error, Code.NotFound)) {
    return (
      <MessagePage title="404 - Not Found">
        <p>User with the id: [{id}] was not found.</p>
      </MessagePage>
    );
  }
  return <RouteError error={error} />;
}

/** A group, at its place on its super group's page. */
function groupLink(superGroupId: string, groupId: string) {
  return linkOptions({
    to: "/super-groups/$id",
    params: { id: superGroupId },
    hash: `g-${groupId}`,
  });
}

function Person() {
  const { id } = Route.useParams();
  const person = useSuspenseQuery(PeopleService.method.getPerson, { id }).data;
  const filters = useLocation({ select: (location) => location.state.peopleFilters });
  const admin = useSession().user?.admin ?? false;

  return (
    <Page
      width="narrow"
      back={{ to: "/users", label: "People", search: { ...filters } }}
      title={person.nick}
      titleId="person-nick"
      leading={
        <PersonAvatar
          id={person.id}
          version={person.avatarVersion}
          name={[person.firstName, person.lastName].join(" ")}
          size={80}
        />
      }
      description={
        <>
          <span>
            {person.firstName} {person.lastName}
          </span>
          <span className="mono ml-2">{person.cid}</span>
        </>
      }
    >
      {admin ? (
        <div className="grid min-w-0 grid-cols-1 gap-4 xl:grid-cols-2 has-[form]:grid-cols-1 xl:has-[form]:grid-cols-1">
          {/* The account's details for admins, or the form that edits them. */}
          <Outlet />
          {/* Keyed, so that one user's recovery link is never shown on another's page. */}
          <SignInMethodsCard key={person.id} userId={person.id} />
        </div>
      ) : (
        <Outlet />
      )}

      <Memberships person={person} />
      <Mates person={person} />
    </Page>
  );
}

function Memberships({ person }: { person: GetPersonResponse }) {
  const list = useDirectoryList(person.memberships.length, "posts");
  return (
    <Section title="Groups" titleId="person-groups" level={3} actions={list.toggle}>
      {person.memberships.length === 0 ? (
        <p className="text-muted-foreground">{person.nick} hasn't been in a group yet.</p>
      ) : (
        <ol
          id={list.id}
          aria-label={`${person.nick}'s groups`}
          className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,18rem),1fr))] gap-2"
        >
          {person.memberships.slice(0, list.visible).map((membership) => {
            const group = groupLink(membership.superGroupId, membership.groupId);
            return (
              <li
                key={`${membership.groupId}-${membership.postId}`}
                className="flex min-w-0 items-center gap-3 rounded-lg border bg-card p-2.5 shadow-card"
              >
                <Link {...group} tabIndex={-1} aria-hidden className="shrink-0">
                  <GroupCover
                    id={membership.groupId}
                    version={membership.groupBannerVersion}
                    lazy
                    className={cn(
                      "aspect-[3/2] w-16 rounded-md border",
                      membership.alumni && "grayscale-85 sepia-30 contrast-95",
                    )}
                  />
                </Link>
                <div className="grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)] gap-0.5">
                  <Link
                    {...group}
                    className="max-w-full min-h-6 justify-self-start font-semibold leading-6 wrap-break-word text-balance hover:text-primary-text hover:underline"
                  >
                    <GroupName name={membership.groupName} />
                  </Link>
                  <span className="text-meta wrap-break-word">
                    <Link
                      to="/posts/$id"
                      params={{ id: membership.postId }}
                      className="inline-flex min-h-6 items-center font-medium text-primary-text hover:underline"
                    >
                      {membership.postName}
                    </Link>
                    {membership.unofficialPostName ? (
                      <span className="ml-1.5 [overflow-wrap:anywhere] text-muted-foreground">
                        {membership.unofficialPostName}
                      </span>
                    ) : null}
                  </span>
                </div>
              </li>
            );
          })}
        </ol>
      )}
    </Section>
  );
}

function Mates({ person }: { person: GetPersonResponse }) {
  const list = useDirectoryList(person.mates.length, "people");
  if (person.mates.length === 0) {
    return null;
  }
  return (
    <Section title="In groups with" titleId="mates-title" level={3} actions={list.toggle}>
      <ul
        id={list.id}
        className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,18rem),1fr))] gap-2"
      >
        {person.mates.slice(0, list.visible).map((mate) => (
          <li
            key={mate.userId}
            className="group relative flex min-w-0 items-center gap-3 rounded-lg border bg-card px-3 py-2.5 shadow-card transition-colors hover:border-primary/40"
          >
            <PersonAvatar
              id={mate.userId}
              version={mate.avatarVersion}
              name={[mate.firstName, mate.lastName].join(" ").trim() || mate.nick}
              size={40}
              lazy
            />
            <span className="grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)]">
              <Link
                to="/users/$id"
                params={{ id: mate.userId }}
                className="max-w-full min-h-6 justify-self-start font-semibold leading-6 wrap-break-word group-hover:text-primary-text after:absolute after:inset-0 after:rounded-lg after:content-['']"
              >
                {mate.nick}
              </Link>
              {mate.firstName || mate.lastName ? (
                <span className="text-meta wrap-break-word text-muted-foreground">
                  {mate.firstName} {mate.lastName}
                </span>
              ) : null}
              <Link
                {...groupLink(mate.superGroupId, mate.groupId)}
                className="relative min-h-6 max-w-full justify-self-start text-meta font-medium wrap-break-word text-primary-text hover:underline"
              >
                <GroupName name={mate.groupName} />
              </Link>
            </span>
          </li>
        ))}
      </ul>
    </Section>
  );
}
