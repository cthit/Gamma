import { createConnectQueryKey, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { useId } from "react";
import { DataTable, DataTableColumns, DataTableEmpty } from "@/components/data-table";
import { Page } from "@/components/page";
import { ActionButton } from "@/components/action-button";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { ThrottlingService, type ThrottlingKey } from "@/gen/gamma/web/v1/admin_pb";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/throttling")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, ThrottlingService.method.listThrottlingKeys, {}),
  component: Throttling,
});

function Throttling() {
  const titleId = useId();
  const { data } = useSuspenseQuery(ThrottlingService.method.listThrottlingKeys, {});
  return (
    <Page title="Throttling" titleId={titleId}>
      <DataTable aria-labelledby={titleId}>
        <DataTableColumns
          columns={[
            "Key",
            { label: "Value", className: "text-right" },
            { label: "Actions", hidden: true, className: "w-0" },
          ]}
        />
        <TableBody>
          {data.keys.length === 0 ? (
            <DataTableEmpty colSpan={3}>Nothing is throttled.</DataTableEmpty>
          ) : (
            data.keys.map((key) => <ThrottlingRow key={key.key} throttling={key} />)
          )}
        </TableBody>
      </DataTable>
    </Page>
  );
}

function ThrottlingRow({ throttling }: { throttling: ThrottlingKey }) {
  const queryClient = useQueryClient();
  const remove = useMutation(ThrottlingService.method.deleteThrottlingKey, {
    onSettled: () =>
      queryClient.invalidateQueries({
        queryKey: createConnectQueryKey({
          schema: ThrottlingService.method.listThrottlingKeys,
          cardinality: undefined,
        }),
      }),
  });
  return (
    <TableRow>
      <TableCell className="font-mono text-[0.8125rem] break-all">{throttling.key}</TableCell>
      <TableCell className="text-right">{throttling.value}</TableCell>
      <TableCell className="text-right">
        <ActionButton
          variant="secondary"
          size="sm"
          className="text-destructive-text"
          action={() => remove.mutateAsync({ key: throttling.key })}
        >
          Delete
        </ActionButton>
      </TableCell>
    </TableRow>
  );
}
