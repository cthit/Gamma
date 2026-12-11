import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

/** Facts as a list of names and values, one per row; stacked on phones. */
export function KeyValue({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <dl
      className={cn(
        "grid grid-cols-1 sm:grid-cols-[minmax(9rem,max-content)_minmax(0,1fr)]",
        className,
      )}
    >
      {children}
    </dl>
  );
}

export function KeyValueRow({ name, children }: { name: ReactNode; children: ReactNode }) {
  return (
    <div className="grid grid-cols-subgrid gap-0.5 border-b py-2.5 first:pt-0 last:border-b-0 last:pb-0 sm:col-span-2 sm:items-baseline">
      <dt className="text-meta font-medium text-muted-foreground sm:pr-6">{name}</dt>
      <dd className="min-w-0 break-words">{children}</dd>
    </div>
  );
}
