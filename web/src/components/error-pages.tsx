import { Link } from "@tanstack/react-router";
import { FileQuestion, KeyRound, ServerCrash, ShieldAlert } from "lucide-react";
import type { ReactNode } from "react";
import { EmptyState } from "@/components/empty-state";
import { Button } from "@/components/ui/button";

/** A message in place of a page, such as "not found", centred in the content area. */
export function MessagePage({
  title,
  children,
  details,
  icon = ShieldAlert,
}: {
  title: string;
  children: ReactNode;
  details?: ReactNode;
  icon?: typeof ShieldAlert;
}) {
  return (
    <EmptyState
      size="page"
      icon={icon}
      title={title}
      action={
        <Button asChild>
          <Link to="/">Go home</Link>
        </Button>
      }
    >
      {children}
      {details}
    </EmptyState>
  );
}

export function NotFoundPage() {
  return (
    <MessagePage title="404" icon={FileQuestion}>
      <p>Page not found.</p>
    </MessagePage>
  );
}

export function UnauthorizedPage() {
  return (
    <MessagePage title="403 - Unauthorized" icon={KeyRound}>
      <p>You are not authorized to view this page.</p>
    </MessagePage>
  );
}

export function ErrorPage({
  status = 500,
  reason = "Internal Server Error",
  message,
  description,
}: {
  status?: number | undefined;
  reason?: string | undefined;
  message?: string | undefined;
  /** What went wrong and what to do, for the user to read, in place of the error's details. */
  description?: string | undefined;
}) {
  if (description) {
    return (
      <MessagePage title={`${status} - ${reason}`} icon={ServerCrash}>
        <p>{description}</p>
      </MessagePage>
    );
  }
  return (
    <MessagePage title={`${status} - ${reason}`} icon={ServerCrash}>
      <p>Something went wrong...</p>
      {message ? (
        <details className="w-full rounded-md border bg-card p-3 text-left text-foreground">
          <summary className="cursor-pointer text-sm font-medium">Error details</summary>
          <pre className="mt-2 overflow-x-auto font-mono text-xs whitespace-pre-wrap">
            {message}
          </pre>
        </details>
      ) : (
        <p>No additional error information is available.</p>
      )}
    </MessagePage>
  );
}
