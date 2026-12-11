import { createFileRoute, Outlet } from "@tanstack/react-router";
import { AppShell } from "@/components/app-shell";
import { RouteError } from "@/components/route-error";

/** Pages for signed in users, inside the header and navigation. */
export const Route = createFileRoute("/_app")({
  component: () => (
    <AppShell>
      <Outlet />
    </AppShell>
  ),
  errorComponent: ({ error }) => (
    <AppShell>
      <RouteError error={error} />
    </AppShell>
  ),
});
