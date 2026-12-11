import { createConnectQueryKey, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { useId } from "react";
import { DataTable, DataTableColumns, DataTableEmpty } from "@/components/data-table";
import { Page } from "@/components/page";
import { ActionButton } from "@/components/action-button";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { ActivationCodeService, type ActivationCode } from "@/gen/gamma/web/v1/admin_pb";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/activation-codes")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, ActivationCodeService.method.listActivationCodes, {}),
  component: ActivationCodes,
});

function ActivationCodes() {
  const titleId = useId();
  const { data } = useSuspenseQuery(ActivationCodeService.method.listActivationCodes, {});
  return (
    <Page title="Activation codes" titleId={titleId}>
      <DataTable aria-labelledby={titleId}>
        <DataTableColumns
          columns={["Cid", "Created at", { label: "Actions", hidden: true, className: "w-0" }]}
        />
        <TableBody>
          {data.activationCodes.length === 0 ? (
            <DataTableEmpty colSpan={3}>No one is waiting to activate their cid.</DataTableEmpty>
          ) : (
            data.activationCodes.map((code) => <ActivationCodeRow key={code.cid} code={code} />)
          )}
        </TableBody>
      </DataTable>
    </Page>
  );
}

function ActivationCodeRow({ code }: { code: ActivationCode }) {
  const queryClient = useQueryClient();
  const remove = useMutation(ActivationCodeService.method.deleteActivationCode, {
    onSettled: () =>
      queryClient.invalidateQueries({
        queryKey: createConnectQueryKey({
          schema: ActivationCodeService.method.listActivationCodes,
          cardinality: undefined,
        }),
      }),
  });
  return (
    <TableRow>
      <TableCell className="font-mono text-[0.8125rem]">{code.cid}</TableCell>
      <TableCell className="text-muted-foreground">
        <time dateTime={code.createdAt} className="whitespace-nowrap">
          {code.createdAt}
        </time>
      </TableCell>
      <TableCell className="text-right">
        <ActionButton
          variant="secondary"
          size="sm"
          className="text-destructive-text"
          action={() => remove.mutateAsync({ cid: code.cid })}
        >
          Delete activation
        </ActionButton>
      </TableCell>
    </TableRow>
  );
}
