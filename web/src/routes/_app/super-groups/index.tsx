import { createFileRoute, redirect } from "@tanstack/react-router";

export const Route = createFileRoute("/_app/super-groups/")({
  beforeLoad: () => {
    throw redirect({ to: "/groups", replace: true });
  },
});
