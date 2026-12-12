import { createFileRoute } from "@tanstack/react-router";
import { UserDetailsCard } from "@/components/people/user-details-card";
import { useSession } from "@/lib/session";

export const Route = createFileRoute("/_app/users/$id/")({
  component: Details,
});

function Details() {
  const { id } = Route.useParams();
  const admin = useSession().user?.admin ?? false;
  return admin ? <UserDetailsCard userId={id} /> : null;
}
