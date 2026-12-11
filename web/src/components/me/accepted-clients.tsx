import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { BadgeCheck } from "lucide-react";
import { DataTable, DataTableColumns } from "@/components/data-table";
import { EmptyState } from "@/components/empty-state";
import { Page } from "@/components/page";
import { Section } from "@/components/section";
import { ActionButton } from "@/components/action-button";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { AcceptedClientsService, type AcceptedClient } from "@/gen/gamma/web/v1/me_pb";
import { acceptedClientsQuery, accountDeletionQuery } from "./queries";

/** The clients you have agreed to share your data with, and retracting that. */
export function AcceptedClients() {
  const { acceptedClients, withdrawnContacts, clientOwners } = useSuspenseQuery(
    AcceptedClientsService.method.getAcceptedClients,
    {},
  ).data;

  return (
    <Page title="Your accepted clients" titleId="page-title" width="narrow">
      <div className="flex flex-col gap-3 text-muted-foreground">
        <p>
          Here are the clients that you have agreed to share your data from Gamma with. You have the
          right to retract that approval at any time. If you have any questions, please do not
          hesitate to contact{" "}
          <a className="link" href="mailto:ita@chalmers.it">
            ita@chalmers.it
          </a>
          .
        </p>
        <p>
          Retracting approval stops further access through that approval and asks Gamma's admins to
          follow up on erasure at official clients. It does not erase copies a client already holds.
          Erasure, where applicable, must happen without undue delay. Reapproving a client does not
          cancel an outstanding erasure request.
        </p>
        <p>
          For official clients, Gamma keeps your CID, user ID, client name and ID, reason and
          request dates until admins resolve the request. On clearance it removes your CID and the
          client name, and keeps the remaining identifiers, dates and clearing admin for 365 days to
          track the handling of your request. These records are personal data.{" "}
          <Link className="link" to="/privacy">
            Read the privacy information
          </Link>
          .
        </p>
      </div>

      {acceptedClients.length > 0 ? (
        <DataTable aria-labelledby="page-title">
          <DataTableColumns
            columns={["Client name", "Description", { label: "Actions", hidden: true }]}
          />
          <TableBody>
            {acceptedClients.map((client) => (
              <AcceptedClientRow key={client.clientUid} client={client} />
            ))}
          </TableBody>
        </DataTable>
      ) : (
        <div className="rounded-lg border bg-card shadow-card">
          <EmptyState icon={BadgeCheck} titleAs="p">
            <p>You haven&apos;t accepted any clients.</p>
          </EmptyState>
        </div>
      )}

      {clientOwners.length > 0 ? (
        <Section
          title="Contact client owners about your data"
          titleId="client-contacts-heading"
          level={3}
          className="border-t pt-6"
        >
          <p>
            For clients made by other users, email the owner to request erasure of previously shared
            data. Gamma cannot verify that they have erased it. Save these contact details before
            deleting your account.
          </p>
          <ul className="flex list-disc flex-col gap-1 pl-5 marker:text-muted-foreground">
            {clientOwners.map((owner) => (
              <li key={owner.email}>
                <strong>{owner.clients.join(", ")}</strong>:{" "}
                <a className="link break-all" href={owner.mailto}>
                  Email {owner.email}
                </a>
              </li>
            ))}
          </ul>
          <p>
            After withdrawal, Gamma keeps a contact reminder until you dismiss it, reapprove the
            client, or your account or the client is deleted. Dismissing the reminder does not send
            an erasure request or confirm erasure.
          </p>
          {withdrawnContacts.length > 0 ? (
            <ul className="divide-y rounded-lg border bg-card shadow-card">
              {withdrawnContacts.map((contact) => (
                <WithdrawnContact key={contact.clientUid} contact={contact} />
              ))}
            </ul>
          ) : null}
        </Section>
      ) : null}
    </Page>
  );
}

/** Approvals, reminders and what deleting the account involves all change together. */
function useRefresh() {
  const queryClient = useQueryClient();
  return () =>
    Promise.all([
      queryClient.invalidateQueries({ queryKey: acceptedClientsQuery().queryKey }),
      queryClient.invalidateQueries({ queryKey: accountDeletionQuery().queryKey }),
    ]);
}

function AcceptedClientRow({ client }: { client: AcceptedClient }) {
  const refresh = useRefresh();
  const retract = useMutation(AcceptedClientsService.method.retractApproval);
  return (
    <TableRow>
      <TableCell className="font-medium">{client.name}</TableCell>
      <TableCell className="min-w-48 text-muted-foreground">{client.description}</TableCell>
      <TableCell className="text-right">
        <ActionButton
          variant="destructive"
          size="sm"
          action={async () => {
            await retract.mutateAsync({ clientUid: client.clientUid });
            await refresh();
          }}
        >
          Retract approval
        </ActionButton>
      </TableCell>
    </TableRow>
  );
}

function WithdrawnContact({ contact }: { contact: AcceptedClient }) {
  const refresh = useRefresh();
  const dismiss = useMutation(AcceptedClientsService.method.dismissContactReminder);
  return (
    <li className="flex flex-wrap items-center justify-between gap-x-3 gap-y-2 px-4 py-3 sm:px-5">
      <span className="font-medium">{contact.name}</span>
      <ActionButton
        variant="secondary"
        size="sm"
        action={async () => {
          await dismiss.mutateAsync({ clientUid: contact.clientUid });
          await refresh();
        }}
      >
        Dismiss contact reminder for {contact.name}
      </ActionButton>
    </li>
  );
}
