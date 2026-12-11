import { Link } from "@tanstack/react-router";
import { FileQuestion } from "lucide-react";
import { EmptyState } from "@/components/empty-state";
import { Button } from "@/components/ui/button";

/** In place of the page of a client or api key that does not exist. */
export function NotFound({
  thing,
  id,
  list,
}: {
  thing: "Client" | "Api key";
  id: string;
  list: { to: "/clients" | "/api-keys"; label: string };
}) {
  return (
    <EmptyState
      size="page"
      icon={FileQuestion}
      title="404 - Not Found"
      action={
        <Button asChild>
          <Link to={list.to}>{list.label}</Link>
        </Button>
      }
    >
      <p className="[overflow-wrap:anywhere]">
        {thing} with the id: [{id}] was not found.
      </p>
    </EmptyState>
  );
}
