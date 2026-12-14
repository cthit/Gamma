import { createConnectQueryKey, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { useId, useState } from "react";
import { DataTable, DataTableColumns, DataTableEmpty } from "@/components/data-table";
import { DetailsDialog } from "@/components/details-dialog";
import { Page } from "@/components/page";
import { PrivateEmail } from "@/components/private-fields";
import { Section } from "@/components/section";
import { Callout } from "@/components/sign-in-card";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from "@/components/ui/alert-dialog";
import { ConfirmButton } from "@/components/confirm-button";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { useBusyScope } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import {
  DataDeletionReason,
  DataDeletionService,
  type OpenDataDeletionRequest,
} from "@/gen/gamma/web/v1/admin_pb";
import { everyFailureShownInPlace } from "@/lib/failures";
import { Field } from "@/lib/forms";
import { errorMessage, fieldErrors } from "@/lib/rpc";
import { sessionQueryKey } from "@/lib/session";
import { RpcForm } from "@/lib/rpc-form";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/data-deletion")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, DataDeletionService.method.getDataDeletion, {}),
  component: DataDeletion,
});

function useRefresh() {
  const queryClient = useQueryClient();
  return () =>
    Promise.all([
      queryClient.invalidateQueries({
        queryKey: createConnectQueryKey({
          schema: DataDeletionService.method.getDataDeletion,
          cardinality: undefined,
        }),
      }),
      queryClient.invalidateQueries({ queryKey: sessionQueryKey }),
    ]);
}

function reasonText(reason: DataDeletionReason) {
  return reason === DataDeletionReason.ACCOUNT_DELETED ? "Account deleted" : "Approval retracted";
}

function days(count: number) {
  return `${count} ${count === 1 ? "day" : "days"}`;
}

function DataDeletion() {
  const titleId = useId();
  const recipientsTitleId = useId();
  const clearedTitleId = useId();
  const { data } = useSuspenseQuery(DataDeletionService.method.getDataDeletion, {});

  return (
    <Page title="Data deletion requests" titleId={titleId}>
      <div className="grid justify-items-start gap-1 text-muted-foreground">
        <p>Respond within one month. Clear a request only after the client confirms erasure.</p>
        <DetailsDialog title="How to handle deletion requests">
          <p>
            Requests follow account deletion or withdrawal of approval for an official client.
            Reapproval does not cancel an open request.
          </p>
          <p>
            Erase data without undue delay where erasure applies. The dates shown are internal
            targets. Escalate exceptions or extensions to{" "}
            <a className="link" href="mailto:ita@chalmers.it">
              IT support
            </a>{" "}
            before the response deadline.
          </p>
          <p>
            Keep requests open if the client cannot be reached, regardless of age. Clearing removes
            the CID and client name. Gamma keeps the IDs for one year as a record of deletion.
          </p>
        </DetailsDialog>
      </div>
      <DataTable aria-labelledby={titleId}>
        <DataTableColumns
          columns={[
            "User",
            "Client",
            "Reason",
            "Response target",
            { label: "Actions", hidden: true, className: "w-0" },
          ]}
        />
        <TableBody>
          {data.openRequests.length === 0 ? (
            <DataTableEmpty colSpan={5}>There are no open requests.</DataTableEmpty>
          ) : (
            data.openRequests.map((request) => (
              <OpenRequestRow key={request.id} request={request} />
            ))
          )}
        </TableBody>
      </DataTable>

      <Section
        title="Daily email"
        titleId={recipientsTitleId}
        description="While there are open requests, these addresses get an email every day with the deadlines."
        className="mt-4"
      >
        {data.recipients.length === 0 ? (
          <Callout tone="danger">No one gets the email. Add at least one address.</Callout>
        ) : (
          <DataTable aria-labelledby={recipientsTitleId}>
            <DataTableColumns
              columns={["Email", { label: "Actions", hidden: true, className: "w-0" }]}
            />
            <TableBody>
              {data.recipients.map((recipient, index) => (
                <RecipientRow key={recipient} email={recipient} position={index + 1} />
              ))}
            </TableBody>
          </DataTable>
        )}
        <AddRecipient />
      </Section>

      <Section
        title="Cleared requests"
        titleId={clearedTitleId}
        description={
          data.clearedRequests.length === 0
            ? undefined
            : "Removed one year after they were cleared."
        }
        className="mt-4"
      >
        {data.clearedRequests.length === 0 ? (
          <p className="text-muted-foreground">No requests have been cleared in the last year.</p>
        ) : (
          <DataTable aria-labelledby={clearedTitleId}>
            <DataTableColumns columns={["User id", "Client uid", "Reason", "Cleared"]} />
            <TableBody>
              {data.clearedRequests.map((request) => (
                <TableRow key={request.id}>
                  <TableCell>
                    <code className={idClass}>{request.userId}</code>
                  </TableCell>
                  <TableCell>
                    <code className={idClass}>{request.clientUid}</code>
                  </TableCell>
                  <TableCell>
                    {reasonText(request.reason)} on <Day date={request.createdOn} />
                  </TableCell>
                  <TableCell>
                    <Day date={request.clearedOn} />
                    <br />
                    <span className="text-meta text-muted-foreground">
                      {request.clearedByName !== undefined
                        ? `by ${request.clearedByName}`
                        : "by a deleted admin"}
                    </span>
                  </TableCell>
                </TableRow>
              ))}
            </TableBody>
          </DataTable>
        )}
      </Section>
    </Page>
  );
}

const idClass = "font-mono text-xs text-muted-foreground [overflow-wrap:anywhere]";

function Day({ date }: { date: string }) {
  return (
    <time dateTime={date} className="whitespace-nowrap">
      {date}
    </time>
  );
}

function OpenRequestRow({ request }: { request: OpenDataDeletionRequest }) {
  const refresh = useRefresh();
  const clear = useMutation(DataDeletionService.method.clearDataDeletionRequest, {
    onSettled: refresh,
  });
  const scope = useBusyScope();
  const clearRequest = () => clear.mutateAsync({ id: request.id });

  return (
    <TableRow>
      <TableCell className="min-w-40">
        <strong className="font-semibold">{request.cid}</strong>
        <br />
        <code className={idClass}>{request.userId}</code>
      </TableCell>
      <TableCell className="min-w-40">
        {request.clientName}
        <br />
        <code className={idClass}>{request.clientUid}</code>
      </TableCell>
      <TableCell className="min-w-40">
        {reasonText(request.reason)} on <Day date={request.createdOn} />
        {request.reApprovedOn ? (
          <>
            <br />
            <strong>
              Approved the client again on <Day date={request.reApprovedOn} />
            </strong>
          </>
        ) : null}
      </TableCell>
      <TableCell>
        <Day date={request.deadline} />
        <br />
        {request.overdue ? (
          <strong className="text-meta font-semibold text-destructive-text">
            Overdue by {days(-request.daysLeft)}
          </strong>
        ) : request.daysLeft === 0 ? (
          <span className="text-meta text-muted-foreground">Due today</span>
        ) : (
          <span className="text-meta text-muted-foreground">{days(request.daysLeft)} left</span>
        )}
      </TableCell>
      <TableCell className="text-right">
        <AlertDialog>
          <BusyScope scope={scope}>
            <AlertDialogTrigger asChild>
              <Button
                variant="secondary"
                size="sm"
                className="text-destructive-text"
                aria-label={`Clear the request for ${request.cid} in ${request.clientName}`}
              >
                Clear
              </Button>
            </AlertDialogTrigger>
          </BusyScope>
          <AlertDialogContent>
            <AlertDialogHeader>
              <AlertDialogTitle>Clear the request?</AlertDialogTitle>
              <AlertDialogDescription>
                Has {request.clientName} deleted the data about {request.cid}? The cid and the
                client name will be removed from the request.
              </AlertDialogDescription>
            </AlertDialogHeader>
            <AlertDialogFooter>
              <AlertDialogCancel>Cancel</AlertDialogCancel>
              <AlertDialogAction
                variant="destructive"
                onClick={() => {
                  void scope.run(clearRequest);
                }}
              >
                Clear
              </AlertDialogAction>
            </AlertDialogFooter>
          </AlertDialogContent>
        </AlertDialog>
      </TableCell>
    </TableRow>
  );
}

function RecipientRow({ email, position }: { email: string; position: number }) {
  const refresh = useRefresh();
  const remove = useMutation(DataDeletionService.method.removeDataDeletionRecipient, {
    onSettled: refresh,
  });
  return (
    <TableRow>
      <TableCell className="break-all">
        <PrivateEmail email={email} />
      </TableCell>
      <TableCell className="text-right">
        <ConfirmButton
          title="Remove this recipient?"
          description={
            <>
              <span className="mb-2 block">
                This address will stop receiving daily deletion reminders.
              </span>
              <PrivateEmail email={email} />
            </>
          }
          triggerVariant="secondary"
          size="sm"
          confirm="Remove"
          action={() => remove.mutateAsync({ email })}
        >
          Remove<span className="sr-only"> recipient {position}</span>
        </ConfirmButton>
      </TableCell>
    </TableRow>
  );
}

function AddRecipient() {
  const refresh = useRefresh();
  const [email, setEmail] = useState("");
  const add = useMutation(DataDeletionService.method.addDataDeletionRecipient, {
    meta: everyFailureShownInPlace,
    onSuccess: async () => {
      setEmail("");
      await refresh();
    },
  });
  const error = add.error
    ? (fieldErrors<"email">(add.error).email ?? errorMessage(add.error))
    : undefined;

  return (
    <RpcForm onSave={() => add.mutateAsync({ email })} className="w-full max-w-md">
      <Field label="Email" error={error}>
        {(control) => (
          <div className="flex gap-2">
            <Input
              {...control}
              name="email"
              type="text"
              inputMode="email"
              autoComplete="off"
              value={email}
              onChange={(event) => {
                setEmail(event.target.value);
              }}
            />
            <Button type="submit" variant="secondary">
              Add
            </Button>
          </div>
        )}
      </Field>
    </RpcForm>
  );
}
