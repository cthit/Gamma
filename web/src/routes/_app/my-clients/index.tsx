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
          Let people sign in to your application with Gamma.{" "}
          <a
            className="link [overflow-wrap:anywhere]"
            href="https://github.com/cthit/Gamma/wiki/Authenticating-With-Gamma"
            target="_blank"
            rel="noopener noreferrer"
          >
            OAuth2 setup guide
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
        Signed-in users can see your email when approving your client or requesting deletion of
        their data.
      </p>
    </Page>
  );
}
