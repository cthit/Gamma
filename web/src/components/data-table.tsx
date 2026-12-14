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

export function DataTable({
  className,
  toolbar,
  children,
  ...props
}: React.ComponentProps<"table"> & {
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

export const clickableRowClass = "relative cursor-pointer";

export const rowLinkClass =
  "rounded-xs font-medium text-foreground underline-offset-4 hover:underline after:absolute after:inset-0 after:content-['']";
