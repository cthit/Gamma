import { createFileRoute } from "@tanstack/react-router";
import { UserDetailsCard } from "@/components/people/user-details-card";
import { useSession } from "@/lib/session";

/** The person page (the parent route) shows admins the account's details here. */
export const Route = createFileRoute("/_app/users/$id/")({
  component: Details,
});

function Details() {
  const { id } = Route.useParams();
  const admin = useSession().user?.admin ?? false;
  return admin ? <UserDetailsCard userId={id} /> : null;
}
