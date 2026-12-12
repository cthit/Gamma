import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

/** Facts as a list of names and values, one per row. */
export function KeyValue({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <dl
      className={cn(
        "grid grid-cols-[minmax(0,43%)_minmax(0,1fr)] sm:grid-cols-[minmax(9rem,max-content)_minmax(0,1fr)]",
        className,
      )}
    >
      {children}
    </dl>
  );
}

export function KeyValueRow({ name, children }: { name: ReactNode; children: ReactNode }) {
  return (
    <div className="col-span-2 grid grid-cols-subgrid items-center gap-1 border-b py-2.5 first:pt-0 last:border-b-0 last:pb-0">
      <dt className="text-meta font-medium text-muted-foreground pr-2 sm:pr-5">{name}</dt>
      <dd className="min-w-0 text-sm wrap-anywhere">{children}</dd>
    </div>
  );
}
