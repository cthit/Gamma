import { useSuspenseQuery } from "@connectrpc/connect-query";
import { Link } from "@tanstack/react-router";
import { TriangleAlert } from "lucide-react";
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
        <Link to="/users/$id" params={{ id: me.id }} className="hover:underline">
          {me.nick}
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
        <article className="flex gap-3 rounded-lg border border-destructive/30 bg-destructive-soft px-4 py-4 text-destructive-text sm:px-5">
          <TriangleAlert aria-hidden className="mt-0.5 size-5 shrink-0" />
          <div className="flex flex-col gap-1">
            <h2 className="text-heading">Urgency for Deletion of This 'Admin' Account</h2>
            <p>
              The security of your system is paramount. Given that accounts with the "admin"
              username tend to attract higher rates of brute-force attack attempts, we strongly
              advise you to delete this account promptly.
            </p>
          </div>
        </article>
      ) : null}
      <SettingsSections>
        <Memberships me={me} />
        <YourInformation me={me} />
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
