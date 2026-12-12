import { Code } from "@connectrpc/connect";
import { useSuspenseQuery } from "@connectrpc/connect-query";
import { ensureQuery } from "@/lib/query";
import { createFileRoute, Link, linkOptions, Outlet } from "@tanstack/react-router";
import { MessagePage } from "@/components/error-pages";
import { Page } from "@/components/page";
import { Section } from "@/components/section";
import { SignInMethodsCard } from "@/components/people/sign-in-methods-card";
import { PeopleService, type GetPersonResponse } from "@/gen/gamma/web/v1/people_pb";
import { groupBannerUrl, userAvatarUrl } from "@/lib/images";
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
  const admin = useSession().user?.admin ?? false;

  return (
    <Page
      width="narrow"
      back={{ to: "/users", label: "People" }}
      title={person.nick}
      titleId="person-nick"
      leading={
        <img
          src={userAvatarUrl(person.id, person.avatarVersion)}
          alt=""
          width={80}
          height={80}
          className="size-16 shrink-0 rounded-full border bg-muted object-cover sm:size-20"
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
      {/* The account's details for admins, or the form that edits them. */}
      <Outlet />
      {/* Keyed, so that one user's recovery link is never shown on another's page. */}
      {admin ? <SignInMethodsCard key={person.id} userId={person.id} /> : null}

      <Section title="Groups" titleId="person-groups" level={3}>
        <Memberships person={person} />
      </Section>
      <Mates person={person} />
    </Page>
  );
}

function Memberships({ person }: { person: GetPersonResponse }) {
  if (person.memberships.length === 0) {
    return <p className="text-muted-foreground">{person.nick} hasn't been in a group yet.</p>;
  }
  return (
    <ol aria-label={`${person.nick}'s groups`} className="grid gap-x-6 gap-y-4 sm:grid-cols-2">
      {person.memberships.map((membership) => {
        const group = groupLink(membership.superGroupId, membership.groupId);
        return (
          <li
            key={`${membership.groupId}-${membership.postId}`}
            className="flex min-w-0 items-center gap-4"
          >
            <Link {...group} tabIndex={-1} aria-hidden className="shrink-0">
              <img
                src={groupBannerUrl(membership.groupId, membership.groupBannerVersion)}
                alt=""
                width={96}
                height={64}
                loading="lazy"
                className={cn(
                  "aspect-[3/2] w-24 rounded-md border bg-muted object-cover",
                  membership.alumni && "grayscale-85 sepia-30 contrast-95",
                )}
              />
            </Link>
            <div className="grid min-w-0 flex-1 gap-0.5">
              <Link
                {...group}
                className="justify-self-start text-heading break-words hover:text-primary-text hover:underline"
              >
                {membership.groupName}
              </Link>
              <span className="text-meta">
                <Link
                  to="/posts/$id"
                  params={{ id: membership.postId }}
                  className="font-medium text-primary-text hover:underline"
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
  );
}

function Mates({ person }: { person: GetPersonResponse }) {
  if (person.mates.length === 0) {
    return null;
  }
  return (
    <Section title="In groups with" titleId="mates-title" level={3}>
      <ul className="grid gap-x-5 gap-y-3 sm:grid-cols-2 lg:grid-cols-3">
        {person.mates.map((mate) => (
          <li key={mate.userId} className="flex items-center gap-3">
            <img
              src={userAvatarUrl(mate.userId, mate.avatarVersion)}
              alt=""
              width={40}
              height={40}
              loading="lazy"
              className="size-10 shrink-0 rounded-full bg-muted object-cover"
            />
            <span className="grid min-w-0">
              <Link
                to="/users/$id"
                params={{ id: mate.userId }}
                className="inline-flex min-h-6 items-center justify-self-start font-semibold hover:text-primary-text hover:underline"
              >
                {mate.nick}
              </Link>
              <Link
                {...groupLink(mate.superGroupId, mate.groupId)}
                className="inline-flex min-h-6 items-center justify-self-start text-meta text-muted-foreground hover:text-foreground hover:underline"
              >
                {mate.groupName}
              </Link>
            </span>
          </li>
        ))}
      </ul>
    </Section>
  );
}
