import { Code } from "@connectrpc/connect";
import { createFileRoute } from "@tanstack/react-router";
import { ClientPage } from "@/components/clients/client-page";
import { NotFound } from "@/components/clients/not-found";
import { ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import { SearchService } from "@/gen/gamma/web/v1/search_pb";
import { hasCode } from "@/lib/rpc";
import { RouteError } from "@/components/route-error";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/clients/$id")({
  loader: ({ context: { queryClient }, params, ...load }) =>
    Promise.all([
      ensureQuery(queryClient, load, ClientsService.method.getClient, { id: params.id }),
      ensureQuery(queryClient, load, ClientsService.method.getClientFormOptions, {}),
      ensureQuery(queryClient, load, SearchService.method.getSearchIndex, {}),
    ]),
  component: Client,
  errorComponent: ({ error }) =>
    hasCode(error, Code.NotFound) ? <ClientNotFound /> : <RouteError error={error} />,
});

function Client() {
  const { id } = Route.useParams();
  // A page of its own for each client, so nothing of one client is shown for another.
  return <ClientPage key={id} id={id} />;
}

function ClientNotFound() {
  const { id } = Route.useParams();
  return <NotFound thing="Client" id={id} list={{ to: "/clients", label: "Go to all clients" }} />;
}
