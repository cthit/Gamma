import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useId } from "react";
import { ClientsTable } from "@/components/clients/clients-table";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/clients/")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, ClientsService.method.listOfficialClients, {}),
  component: OfficialClients,
});

function OfficialClients() {
  const titleId = useId();
  const { clients } = useSuspenseQuery(ClientsService.method.listOfficialClients, {}).data;
  return (
    <Page
      title="Official clients"
      titleId={titleId}
      actions={
        <Button asChild>
          <Link to="/clients/create">
            <Plus aria-hidden />
            Create client
          </Link>
        </Button>
      }
    >
      <ClientsTable
        labelledBy={titleId}
        rows={clients.map((client) => ({ client }))}
        empty="There are no official clients yet."
      />
    </Page>
  );
}
