import type * as React from "react";
import { Skeleton } from "@/components/ui/skeleton";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import { cn } from "@/lib/utils";

/**
 * Gamma's one table: on a card, 44px rows, a muted header of small capitals. On narrow screens a
 * wide table scrolls sideways inside its card, never the page.
 *
 * - Name it with `aria-labelledby` (the page or section title) or a `<TableCaption>`.
 * - Make the primary column a link with `rowLinkClass`: the whole row is clickable, and the link
 *   is the one thing a keyboard or screen reader user meets. Give other controls in such a row
 *   `relative z-10` so they stay on top.
 * - Right align numbers with `className="text-right"` on the head and cells.
 */
export function DataTable({
  className,
  toolbar,
  children,
  ...props
}: React.ComponentProps<"table"> & {
  /** A row above the table inside the card, such as a search box. */
  toolbar?: React.ReactNode;
}) {
  return (
    <div
      data-slot="data-table"
      className="flex min-w-0 flex-col overflow-hidden rounded-lg border bg-card shadow-card"
    >
      {toolbar ? <div className="border-b px-4 py-3 sm:px-5">{toolbar}</div> : null}
      <Table className={className} {...props}>
        {children}
      </Table>
    </div>
  );
}

/** The header row of a `DataTable`, from column names. Hidden names are only read out. */
export function DataTableColumns({
  columns,
}: {
  columns: (string | { label: string; hidden?: boolean; className?: string })[];
}) {
  return (
    <TableHeader>
      <TableRow>
        {columns.map((column) => {
          const {
            label,
            hidden = false,
            className,
          } = typeof column === "string" ? { label: column } : column;
          return (
            <TableHead key={label} className={className}>
              {hidden ? <span className="sr-only">{label}</span> : label}
            </TableHead>
          );
        })}
      </TableRow>
    </TableHeader>
  );
}

/** The one row of a table with nothing in it, as high as a row of data. */
export function DataTableEmpty({
  colSpan,
  children,
}: {
  colSpan: number;
  children: React.ReactNode;
}) {
  return (
    <TableRow className="hover:bg-transparent">
      <TableCell colSpan={colSpan} className="h-32 text-center text-sm text-muted-foreground">
        {children}
      </TableCell>
    </TableRow>
  );
}

/** Rows of grey bars as high as rows of data, while a table's data loads. */
export function DataTableSkeleton({ columns, rows = 5 }: { columns: number; rows?: number }) {
  return (
    <TableBody aria-hidden>
      {Array.from({ length: rows }, (_, row) => (
        <TableRow key={row} className="hover:bg-transparent">
          {Array.from({ length: columns }, (_, column) => (
            <TableCell key={column}>
              <Skeleton className={cn("h-4", column === 0 ? "w-40" : "w-20")} />
            </TableCell>
          ))}
        </TableRow>
      ))}
    </TableBody>
  );
}

/** The row of a table whose primary column is a link with `rowLinkClass`. */
export const clickableRowClass = "relative cursor-pointer";

/** The link of a row's primary column. It covers the whole row of a `clickableRowClass` row. */
export const rowLinkClass =
  "rounded-xs font-medium text-foreground underline-offset-4 hover:underline after:absolute after:inset-0 after:content-['']";
