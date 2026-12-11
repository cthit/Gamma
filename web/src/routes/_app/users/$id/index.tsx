import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute } from "@tanstack/react-router";
import { UserDetailsCard } from "@/components/people/user-details-card";
import { PeopleService } from "@/gen/gamma/web/v1/people_pb";
import { useSession } from "@/lib/session";

/** The person page (the parent route) shows admins the account's details here. */
export const Route = createFileRoute("/_app/users/$id/")({
  component: Details,
});

function Details() {
  const { id } = Route.useParams();
  const { avatarVersion } = useSuspenseQuery(PeopleService.method.getPerson, { id }).data;
  const admin = useSession().user?.admin ?? false;
  return admin ? <UserDetailsCard userId={id} avatarVersion={avatarVersion} /> : null;
}
