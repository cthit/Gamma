import { useSuspenseQuery } from "@connectrpc/connect-query";
import { Link } from "@tanstack/react-router";
import { ArrowRight, ArrowUpRight, Users, BookOpen, TriangleAlert } from "lucide-react";
import { Page } from "@/components/page";
import { SettingsSections } from "@/components/section";
import { MeService } from "@/gen/gamma/web/v1/me_pb";
import { Memberships } from "./memberships";
import { AvatarPicker } from "./avatar-picker";
import { YourInformation } from "./your-information";

/** Home: you, your groups and your account, as settings sections under your name. */
export function Home() {
  const me = useSuspenseQuery(MeService.method.getMe, {}).data;
  return (
    <Page
      width="narrow"
      titleId="me-nick"
      leading={<AvatarPicker hasAvatar={me.hasAvatar} />}
      title={
        <Link
          to="/users/$id"
          params={{ id: me.id }}
          className="group inline-flex items-center gap-2 hover:text-primary-text hover:underline"
          title="View your directory profile"
        >
          {me.nick}
          <ArrowUpRight
            aria-hidden
            className="size-5 shrink-0 text-muted-foreground group-hover:text-primary-text"
          />
        </Link>
      }
      description={
        <p className="flex flex-wrap items-baseline gap-x-2">
          <span>
            {me.firstName} {me.lastName}
          </span>
          <span className="mono">{me.cid}</span>
        </p>
      }
    >
      {me.cid === "admin" ? (
        <article className="flex gap-3 rounded-lg border border-warning-text/25 bg-warning-soft px-4 py-3 text-sm text-warning-text sm:px-5">
          <TriangleAlert aria-hidden className="mt-0.5 size-5 shrink-0" />
          <div className="flex flex-col gap-1">
            <h2 className="font-semibold">Retire the default admin account</h2>
            <p>
              The default username is easy to guess. Before deleting this account, make sure another
              admin can sign in with a passkey.
            </p>
          </div>
        </article>
      ) : null}
      <ExploreDirectory />
      <SettingsSections>
        {me.memberships.length > 0 ? <Memberships me={me} /> : null}
        <YourInformation me={me} />
        {me.memberships.length === 0 ? <Memberships me={me} /> : null}
      </SettingsSections>
      <p className="border-t pt-6 text-meta text-muted-foreground">
        Leaving?{" "}
        <Link to="/delete-your-account" className="link">
          Delete your account
        </Link>{" "}
        and stop clients you have accepted from getting your data.
      </p>
    </Page>
  );
}

function ExploreDirectory() {
  return (
    <nav aria-label="Explore the directory" className="grid gap-3 sm:grid-cols-2 sm:gap-4">
      {[
        {
          to: "/users",
          icon: Users,
          title: "Find people",
          hint: "Look up students by name, nick, CID or group.",
        },
        {
          to: "/groups",
          icon: BookOpen,
          title: "Explore groups",
          hint: "Meet the committees and browse past years.",
        },
      ].map(({ to, icon: Icon, title, hint }) => (
        <Link
          key={to}
          to={to}
          className="group flex items-center gap-3.5 rounded-lg border border-primary/20 bg-primary-soft px-4 py-3 transition-[border-color,box-shadow] hover:border-primary/50 hover:shadow-raised sm:px-5 sm:py-4"
        >
          <Icon aria-hidden className="size-6 shrink-0 text-primary-text" />
          <span className="grid gap-0.5">
            <span className="font-semibold text-primary-text">{title}</span>
            <span className="text-meta text-foreground/80">{hint}</span>
          </span>
          <ArrowRight
            aria-hidden
            className="ml-auto size-4 shrink-0 text-primary-text motion-safe:transition-transform motion-safe:group-hover:translate-x-0.5"
          />
        </Link>
      ))}
    </nav>
  );
}
