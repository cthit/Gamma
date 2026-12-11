import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { useState } from "react";
import { invalidateGroups, requireAdmin, superGroupTypesQuery } from "@/components/groups/queries";
import {
  clickableRowClass,
  DataTable,
  DataTableColumns,
  DataTableEmpty,
  rowLinkClass,
} from "@/components/data-table";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { SuperGroupTypesService } from "@/gen/gamma/web/v1/groups_pb";
import { Field } from "@/lib/forms";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/types/")({
  loader: async ({ context: { queryClient }, ...load }) => {
    await requireAdmin(queryClient, load);
    await ensureQuery(queryClient, load, SuperGroupTypesService.method.listSuperGroupTypes, {});
  },
  component: TypesPage,
});

/** The types of super groups, such as committee or society. */
function TypesPage() {
  const { data } = useSuspenseQuery(superGroupTypesQuery());
  return (
    <Page title="Types" titleId="page-title" width="narrow">
      <CreateType />
      <DataTable aria-labelledby="page-title">
        <DataTableColumns columns={["Name"]} />
        <TableBody>
          {data.types.length === 0 ? (
            <DataTableEmpty colSpan={1}>There are no super group types yet.</DataTableEmpty>
          ) : null}
          {data.types.map((type) => (
            <TableRow key={type} className={clickableRowClass}>
              <TableCell>
                <Link to="/types/$type" params={{ type }} className={rowLinkClass}>
                  {type}
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </DataTable>
    </Page>
  );
}

function CreateType() {
  const queryClient = useQueryClient();
  const create = useMutation(SuperGroupTypesService.method.createSuperGroupType, {
    meta: fieldFailuresShownInPlace,
  });
  const [type, setType] = useState("");
  const errors = fieldErrors<"type">(create.error);

  async function submit() {
    await create.mutateAsync({ type });
    await invalidateGroups(queryClient);
  }

  return (
    <Card>
      <CardHeader>
        <CardTitle>Create new super group type</CardTitle>
      </CardHeader>
      <CardContent>
        <RpcForm
          onSave={submit}
          onSaved={() => {
            setType("");
          }}
          className="flex flex-col gap-3 sm:flex-row sm:items-start"
        >
          <Field label="Type" error={errors.type} className="grow">
            {(control) => (
              <Input
                {...control}
                name="type"
                autoComplete="off"
                value={type}
                onChange={(event) => {
                  setType(event.currentTarget.value);
                }}
              />
            )}
          </Field>
          <Button type="submit" className="sm:mt-6.5">
            Save
          </Button>
        </RpcForm>
      </CardContent>
    </Card>
  );
}
