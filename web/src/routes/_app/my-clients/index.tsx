import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { ExternalLink, Plus } from "lucide-react";
import { useId } from "react";
import { ClientsTable } from "@/components/clients/clients-table";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/my-clients/")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, ClientsService.method.listMyClients, {}),
  component: MyClients,
});

function MyClients() {
  const titleId = useId();
  const { clients } = useSuspenseQuery(ClientsService.method.listMyClients, {}).data;
  return (
    <Page
      title="Your clients"
      titleId={titleId}
      description={
        <p className="max-w-3xl">
          Here you are able to create your own OAuth2 client to authenticate Gamma with! Read more
          about how here:{" "}
          <a
            className="link [overflow-wrap:anywhere]"
            href="https://github.com/cthit/Gamma/wiki/Authenticating-With-Gamma"
            target="_blank"
            rel="noopener noreferrer"
          >
            github.com/cthit/Gamma/wiki/Authenticating-With-Gamma
            <ExternalLink aria-hidden className="ml-1 inline size-3.5 align-[-0.125em]" />
            <span className="sr-only"> (opens in a new tab)</span>
          </a>
        </p>
      }
      actions={
        <Button asChild>
          <Link to="/my-clients/create">
            <Plus aria-hidden />
            Create client
          </Link>
        </Button>
      }
    >
      <ClientsTable
        labelledBy={titleId}
        rows={clients.map((client) => ({ client }))}
        empty="You have no clients yet."
      />
      <p className="max-w-3xl text-meta text-muted-foreground">
        Your email is shown to users who are asked to approve your clients, so that they can ask you
        questions, and to users who have approved them, on the page for deleting their account, so
        that they can ask you to delete the data your clients have about them. It is only shown to
        users who are signed in to Gamma, never to anyone who is not.
      </p>
    </Page>
  );
}
