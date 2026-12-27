import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useId } from "react";
import { ScopeBadges } from "@/components/clients/api-key-scopes";
import {
  clickableRowClass,
  DataTable,
  DataTableColumns,
  DataTableEmpty,
  rowLinkClass,
} from "@/components/data-table";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { ApiKeysService } from "@/gen/gamma/web/v1/clients_pb";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/api-keys/")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, ApiKeysService.method.listApiKeys, {}),
  component: ApiKeys,
});

function ApiKeys() {
  const titleId = useId();
  const { apiKeys } = useSuspenseQuery(ApiKeysService.method.listApiKeys, {}).data;
  return (
    <Page
      title="Api keys"
      titleId={titleId}
      actions={
        <Button asChild>
          <Link to="/api-keys/create">
            <Plus aria-hidden />
            Create api key
          </Link>
        </Button>
      }
    >
      <DataTable aria-labelledby={titleId}>
        <DataTableColumns columns={["Name", "Scopes"]} />
        <TableBody>
          {apiKeys.length === 0 ? (
            <DataTableEmpty colSpan={2}>There are no api keys yet.</DataTableEmpty>
          ) : (
            apiKeys.map((apiKey) => (
              <TableRow key={apiKey.id} className={clickableRowClass}>
                <TableCell className="min-w-40">
                  <Link className={rowLinkClass} to="/api-keys/$id" params={{ id: apiKey.id }}>
                    {apiKey.prettyName}
                  </Link>
                </TableCell>
                <TableCell>
                  <ScopeBadges scopes={apiKey.scopes} />
                </TableCell>
              </TableRow>
            ))
          )}
        </TableBody>
      </DataTable>
    </Page>
  );
}
