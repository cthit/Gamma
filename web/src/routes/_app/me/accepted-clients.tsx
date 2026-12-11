import { AcceptedClientsService } from "@/gen/gamma/web/v1/me_pb";
import { createFileRoute } from "@tanstack/react-router";
import { AcceptedClients } from "@/components/me/accepted-clients";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/me/accepted-clients")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, AcceptedClientsService.method.getAcceptedClients, {}),
  component: AcceptedClients,
});
