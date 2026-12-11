import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute } from "@tanstack/react-router";
import { CreateClientForm } from "@/components/clients/create-client-form";
import { requireAdminPage } from "@/components/clients/queries";
import { ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/clients/create")({
  loader: async ({ context, ...load }) => {
    await requireAdminPage(context.queryClient, load);
    await ensureQuery(context.queryClient, load, ClientsService.method.getClientFormOptions, {});
  },
  component: CreateOfficialClient,
});

function CreateOfficialClient() {
  const options = useSuspenseQuery(ClientsService.method.getClientFormOptions, {}).data;
  return <CreateClientForm title="Create client" superGroups={options.superGroups} />;
}
