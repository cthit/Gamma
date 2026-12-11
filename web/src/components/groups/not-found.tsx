import { Code } from "@connectrpc/connect";
import { Link } from "@tanstack/react-router";
import { FileQuestion } from "lucide-react";
import type { ReactNode } from "react";
import { EmptyState } from "@/components/empty-state";
import { RouteError } from "@/components/route-error";
import { Button } from "@/components/ui/button";
import { hasCode } from "@/lib/rpc";

/** "Not found" for a group, super group or type, with a way back to all of them. */
export function NotFoundOr({
  error,
  children,
  back,
}: {
  error: unknown;
  children: ReactNode;
  back: { to: "/groups" | "/types"; label: string };
}) {
  if (!hasCode(error, Code.NotFound)) {
    return <RouteError error={error} />;
  }
  return (
    <EmptyState
      size="page"
      icon={FileQuestion}
      title="404 - Not Found"
      action={
        <Button asChild>
          <Link to={back.to}>{back.label}</Link>
        </Button>
      }
    >
      <p className="break-words">{children}</p>
    </EmptyState>
  );
}
