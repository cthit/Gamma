import type { ReactNode } from "react";

/**
 * Facts as names and values, one per row with a rule between: side by side on wide screens, the
 * name above the value on phones.
 */
export function KeyValueList({ children }: { children: ReactNode }) {
  return (
    <dl className="grid grid-cols-1 divide-y sm:grid-cols-[11rem_minmax(0,1fr)] sm:divide-y-0 [&>div:last-child>*]:border-b-0">
      {children}
    </dl>
  );
}

export function KeyValue({ name, children }: { name: ReactNode; children: ReactNode }) {
  return (
    <div className="flex flex-col gap-1 py-2.5 first:pt-0 last:pb-0 sm:contents">
      <dt className="text-meta font-medium text-muted-foreground sm:border-b sm:py-2.5 sm:pr-6">
        {name}
      </dt>
      <dd className="min-w-0 [overflow-wrap:anywhere] sm:border-b sm:py-2.5">{children}</dd>
    </div>
  );
}
