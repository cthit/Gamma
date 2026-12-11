import { createFileRoute, redirect } from "@tanstack/react-router";

/** Super groups are listed on the groups page, which shows one card per super group. */
export const Route = createFileRoute("/_app/super-groups/")({
  beforeLoad: () => {
    throw redirect({ to: "/groups", replace: true });
  },
});
