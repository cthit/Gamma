import { createConnectQueryKey, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { useId, useState } from "react";
import { DataTable, DataTableColumns, DataTableEmpty } from "@/components/data-table";
import { Page } from "@/components/page";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { AllowListService, type AllowedCid } from "@/gen/gamma/web/v1/admin_pb";
import { everyFailureShownInPlace } from "@/lib/failures";
import { Field } from "@/lib/forms";
import { errorMessage, fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { ensureQuery } from "@/lib/query";

const allowListKey = createConnectQueryKey({
  schema: AllowListService.method.listAllowedCids,
  cardinality: undefined,
});

export const Route = createFileRoute("/_app/allow-list")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, AllowListService.method.listAllowedCids, {}),
  component: AllowList,
});

function AllowList() {
  const titleId = useId();
  const { data } = useSuspenseQuery(AllowListService.method.listAllowedCids, {});
  return (
    <Page
      title="Allowed cids"
      titleId={titleId}
      description="Cids that may create an account in Gamma."
    >
      {/* The form beside the list on wide screens, above it on narrow ones. */}
      <div className="grid items-start gap-6 lg:grid-cols-[minmax(0,1fr)_20rem]">
        <div className="lg:order-last">
          <AllowCid />
        </div>
        <DataTable aria-labelledby={titleId}>
          <DataTableColumns
            columns={["Cid", { label: "Actions", hidden: true, className: "w-0" }]}
          />
          <TableBody>
            {data.allowedCids.length === 0 ? (
              <DataTableEmpty colSpan={2}>No cids are allowed.</DataTableEmpty>
            ) : (
              data.allowedCids.map((allowed) => (
                <AllowedCidRow key={allowed.cid} allowed={allowed} />
              ))
            )}
          </TableBody>
        </DataTable>
      </div>
    </Page>
  );
}

function AllowCid() {
  const queryClient = useQueryClient();
  const [cid, setCid] = useState("");
  const allow = useMutation(AllowListService.method.allowCid, {
    meta: everyFailureShownInPlace,
    onSuccess: async () => {
      setCid("");
      await queryClient.invalidateQueries({ queryKey: allowListKey });
    },
  });
  const error = allow.error
    ? (fieldErrors<"cid">(allow.error).cid ?? errorMessage(allow.error))
    : undefined;

  return (
    <RpcForm onSave={() => allow.mutateAsync({ cid })}>
      <Card>
        <CardHeader>
          <CardTitle>Allow new cid</CardTitle>
        </CardHeader>
        <CardContent>
          <Field label="Cid" error={error}>
            {(control) => (
              <Input
                {...control}
                name="cid"
                autoComplete="off"
                spellCheck={false}
                value={cid}
                onChange={(event) => {
                  setCid(event.target.value);
                }}
              />
            )}
          </Field>
        </CardContent>
        <CardFooter>
          <Button type="submit">Active</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

function AllowedCidRow({ allowed }: { allowed: AllowedCid }) {
  const queryClient = useQueryClient();
  const remove = useMutation(AllowListService.method.removeAllowedCid, {
    onSettled: () => queryClient.invalidateQueries({ queryKey: allowListKey }),
  });
  return (
    <TableRow>
      <TableCell className="font-mono text-[0.8125rem]">{allowed.cid}</TableCell>
      <TableCell className="text-right whitespace-nowrap">
        {allowed.hasActivationCode ? (
          <span className="text-meta text-muted-foreground">Has activation code</span>
        ) : (
          <ActionButton
            variant="secondary"
            size="sm"
            className="text-destructive-text"
            action={() => remove.mutateAsync({ cid: allowed.cid })}
          >
            Retract approval
          </ActionButton>
        )}
      </TableCell>
    </TableRow>
  );
}
