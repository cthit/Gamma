import type { QueryClient } from "@tanstack/react-query";
import { createRootRouteWithContext, Outlet, useRouterState } from "@tanstack/react-router";
import { AppShell } from "@/components/app-shell";
import { ErrorPage, MessagePage, NotFoundPage } from "@/components/error-pages";
import { RouteError } from "@/components/route-error";
import { serverError, type ServerError } from "@/lib/server-error";
import { loadSession, useSession } from "@/lib/session";
import { Backdrop, Lockup } from "@/components/sign-in-card";
import { Toaster } from "@/components/toaster";

export interface RouterContext {
  queryClient: QueryClient;
}

export const Route = createRootRouteWithContext<RouterContext>()({
  // Before any page's loader, since every call needs the session's CSRF token.
  beforeLoad: ({ context, ...load }) => loadSession(context.queryClient, load),
  component: Root,
  notFoundComponent: NotFoundPage,
  errorComponent: ({ error }) => <RouteError error={error} />,
});

function Root() {
  const pathname = useRouterState({ select: (state) => state.location.pathname });
  return (
    <>
      {serverError?.pathname === pathname ? <ServerErrorPage error={serverError} /> : <Outlet />}
      <Toaster />
    </>
  );
}

function ServerErrorPage({ error }: { error: ServerError }) {
  const { user } = useSession();
  const page =
    error.kind === "not-found" ? (
      <NotFoundPage />
    ) : error.kind === "no-access-to-client" ? (
      <MessagePage title="Missing access to client">
        <p>
          You are missing access to authorize with this client. Please contact{" "}
          <a className="link" href="mailto:ita@chalmers.it">
            IT support
          </a>{" "}
          if you have any questions.
        </p>
      </MessagePage>
    ) : (
      <ErrorPage status={error.status} reason={error.reason} message={error.message} />
    );
  if (user) {
    return <AppShell>{page}</AppShell>;
  }
  return (
    <main
      id="main"
      tabIndex={-1}
      className="flex min-h-dvh items-start justify-center px-4 py-6 outline-none sm:items-center sm:px-6 sm:py-12"
    >
      <Backdrop />
      <div className="flex w-full max-w-[28rem] min-w-0 flex-col overflow-hidden rounded-xl border bg-card text-card-foreground shadow-overlay">
        <Lockup />
        <div className="px-6 sm:px-8">{page}</div>
      </div>
    </main>
  );
}
