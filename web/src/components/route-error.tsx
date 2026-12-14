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

export function RouteError({ error }: { error: unknown }) {
  const kept = useKeptCredentials();
  if (isSignInStep(error)) {
    const reload = error instanceof ConnectError && error.findDetails(RedirectSchema)[0]?.reload;
    return <LoadForReal forNewToken={reload ?? false} />;
  }
  if (isAbandonedSignInStep(error)) {
    return <LoadForReal forNewToken={false} />;
  }
  if (kept && mayPassOnRetry(error)) {
    return <LoadAgainForCredentials what={kept.what} error={error} />;
  }
  if (isMissingFile(error)) {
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

function isMissingFile(error: unknown): boolean {
  return (
    error instanceof TypeError &&
    /dynamically imported module|importing a module script failed/i.test(error.message)
  );
}
