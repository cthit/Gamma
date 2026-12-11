import { Code, ConnectError } from "@connectrpc/connect";
import { useLocation, useRouter } from "@tanstack/react-router";
import { ServerCrash } from "lucide-react";
import { useEffect, useState } from "react";
import { useKeptCredentials } from "@/components/clients/one-time-credentials";
import { EmptyState } from "@/components/empty-state";
import { ErrorPage, NotFoundPage, UnauthorizedPage } from "@/components/error-pages";
import { Button } from "@/components/ui/button";
import { RedirectSchema } from "@/gen/gamma/web/v1/errors_pb";
import {
  errorMessage,
  isAbandonedSignInStep,
  isRenewFailed,
  isSignInStep,
  loadPage,
  mayPassOnRetry,
  reloadForNewToken,
} from "@/lib/rpc";

/** Errors of a page's data: missing things are "not found", forbidden ones "unauthorized". */
export function RouteError({ error }: { error: unknown }) {
  // Kept only for an error that loading the page again may help (see openWithCredentials).
  const kept = useKeptCredentials();
  if (isSignInStep(error)) {
    const reload = error instanceof ConnectError && error.findDetails(RedirectSchema)[0]?.reload;
    return <LoadForReal forNewToken={reload ?? false} />;
  }
  // The page joined a call for the same data that an earlier navigation made, which needed a step
  // once the user had gone elsewhere: this page needs it as well.
  if (isAbandonedSignInStep(error)) {
    return <LoadForReal forNewToken={false} />;
  }
  if (kept && mayPassOnRetry(error)) {
    return <LoadAgainForCredentials what={kept.what} error={error} />;
  }
  if (isMissingFile(error)) {
    // The router has loaded the page again already, once for each file that failed.
    return <ErrorPage description="This page could not be loaded. Reload the page to try again." />;
  }
  if (isRenewFailed(error)) {
    return <ErrorPage description={error.rawMessage} />;
  }
  if (error instanceof ConnectError) {
    if (error.code === Code.NotFound) {
      return <NotFoundPage />;
    }
    if (error.code === Code.PermissionDenied) {
      return <UnauthorizedPage />;
    }
    return <ErrorPage message={error.rawMessage} />;
  }
  return <ErrorPage />;
}

/**
 * The error of a page that was opened to show something made for it once, such as a new api key
 * token, but failed to load: it is kept while the user stays (see openWithCredentials), and shown
 * once the page loads.
 */
function LoadAgainForCredentials({ what, error }: { what: string; error: unknown }) {
  const router = useRouter();
  return (
    <EmptyState
      size="page"
      icon={ServerCrash}
      title="This page could not be loaded"
      action={
        <Button
          onClick={() => {
            void router.invalidate();
          }}
        >
          Try again
        </Button>
      }
    >
      <p>{errorMessage(error)}</p>
      <p>
        Your new {what} was made, and is shown once, on this page. Try again to load it. If you go
        elsewhere, it can&apos;t be shown again.
      </p>
    </EmptyState>
  );
}

/**
 * Loads the page again, for real, when its data needs a sign-in step that a preload ran into, or a
 * call of an earlier navigation that the page shared. A page that is opened while its preload is
 * still loading shares the preload's calls, which never leave for a step, and TanStack Query joins
 * a call for the same data that is still under way, whichever navigation made it. Loading the page
 * anew makes calls of its own, which go to the step and make Gamma return to this page afterwards.
 *
 * When the step is loading the page again for a new CSRF token, it is loaded only once, like any
 * other call that Gamma tells so: should the new token fail as well, the page says so instead.
 */
function LoadForReal({ forNewToken }: { forNewToken: boolean }) {
  const href = useLocation({ select: (location) => location.href });
  const [failed, setFailed] = useState<string>();
  useEffect(() => {
    Promise.resolve()
      .then(() => (forNewToken ? reloadForNewToken(href) : loadPage(href)))
      .catch((error: unknown) => {
        setFailed(errorMessage(error));
      });
  }, [href, forNewToken]);
  return failed ? <ErrorPage description={failed} /> : null;
}

/**
 * Whether a page's own file failed to load: after a deploy, the files of the version that the
 * browser loaded are gone. Browsers word this differently.
 */
function isMissingFile(error: unknown): boolean {
  return (
    error instanceof TypeError &&
    /dynamically imported module|importing a module script failed/i.test(error.message)
  );
}
