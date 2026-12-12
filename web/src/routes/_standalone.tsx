import { createFileRoute, Outlet } from "@tanstack/react-router";

/** Pages without the navigation, such as signing in and registering. */
export const Route = createFileRoute("/_standalone")({
  component: Standalone,
});

function Standalone() {
  return (
    <div className="relative isolate flex min-h-dvh flex-col bg-slate-950">
      <a
        href="#main"
        className="sr-only z-[70] rounded-md bg-card px-4 py-2 font-semibold shadow-overlay focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
      >
        Skip to main content
      </a>
      <Outlet />
    </div>
  );
}
