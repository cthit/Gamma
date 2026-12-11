import { Link } from "@tanstack/react-router";
import type { ReactNode } from "react";
import {
  clickableRowClass,
  DataTable,
  DataTableColumns,
  DataTableEmpty,
  rowLinkClass,
} from "@/components/data-table";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import type { ClientSummary } from "@/gen/gamma/web/v1/clients_pb";
import { Copyable } from "./copyable";

const noColumns: string[] = [];

/**
 * A table of clients: the name links to the client's page, which the whole row opens, and the
 * client id can be copied. `extraColumns` and each row's `cells` add columns, such as who owns
 * the client.
 */
export function ClientsTable({
  labelledBy,
  rows,
  empty,
  extraColumns = noColumns,
}: {
  labelledBy: string;
  rows: { client: ClientSummary; cells?: ReactNode }[];
  empty: string;
  extraColumns?: string[];
}) {
  const columns = ["Name", "Client ID", ...extraColumns];
  return (
    <DataTable aria-labelledby={labelledBy}>
      <DataTableColumns columns={columns} />
      <TableBody>
        {rows.length === 0 ? (
          <DataTableEmpty colSpan={columns.length}>{empty}</DataTableEmpty>
        ) : (
          rows.map(({ client, cells }) => (
            <TableRow key={client.id} className={clickableRowClass}>
              <TableCell className="min-w-40">
                <Link className={rowLinkClass} to="/clients/$id" params={{ id: client.id }}>
                  {client.prettyName}
                </Link>
              </TableCell>
              <TableCell>
                <Copyable value={client.clientId} label={`client id ${client.clientId}`} />
              </TableCell>
              {cells}
            </TableRow>
          ))
        )}
      </TableBody>
    </DataTable>
  );
}
