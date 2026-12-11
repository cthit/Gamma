import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { useId } from "react";
import { ClientsTable } from "@/components/clients/clients-table";
import { Page } from "@/components/page";
import { TableCell } from "@/components/ui/table";
import { ClientsService } from "@/gen/gamma/web/v1/clients_pb";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/user-clients")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, ClientsService.method.listUserClients, {}),
  component: UserClients,
});

function UserClients() {
  const titleId = useId();
  const { clients } = useSuspenseQuery(ClientsService.method.listUserClients, {}).data;
  return (
    <Page title="User clients" titleId={titleId}>
      <ClientsTable
        labelledBy={titleId}
        empty="No user has made a client yet."
        extraColumns={["Created by"]}
        rows={clients.flatMap(({ client, ownerId, ownerFullName, ownerEmail, ownerMailto }) =>
          client
            ? [
                {
                  client,
                  cells: (
                    <TableCell>
                      {/* Above the link that covers the row. */}
                      <span className="relative z-10 flex flex-col items-start">
                        <Link className="link" to="/users/$id" params={{ id: ownerId }}>
                          {ownerFullName}
                        </Link>
                        {ownerEmail ? (
                          <a className="link text-meta [overflow-wrap:anywhere]" href={ownerMailto}>
                            {ownerEmail}
                          </a>
                        ) : null}
                      </span>
                    </TableCell>
                  ),
                },
              ]
            : [],
        )}
      />
    </Page>
  );
}
