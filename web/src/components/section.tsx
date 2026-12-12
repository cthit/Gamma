import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

export function Section({
  title,
  titleId,
  description,
  actions,
  level = 2,
  className,
  children,
}: {
  title: ReactNode;
  titleId?: string | undefined;
  description?: ReactNode;
  actions?: ReactNode;
  level?: 2 | 3;
  className?: string;
  children: ReactNode;
}) {
  const Heading = level === 2 ? "h2" : "h3";
  return (
    <section aria-labelledby={titleId} className={cn("flex flex-col gap-2", className)}>
      <div className="flex flex-wrap items-end justify-between gap-x-4 gap-y-2">
        <div className="flex min-w-0 flex-col gap-0.5">
          <Heading id={titleId} className="text-heading">
            {title}
          </Heading>
          {description ? <p className="text-meta text-muted-foreground">{description}</p> : null}
        </div>
        {actions ? <div className="flex flex-wrap items-center gap-2">{actions}</div> : null}
      </div>
      {children}
    </section>
  );
}

export function SettingsSection({
  title,
  titleId,
  description,
  aside,
  className,
  children,
}: {
  title: ReactNode;
  titleId?: string | undefined;
  description?: ReactNode;
  aside?: ReactNode;
  className?: string;
  children: ReactNode;
}) {
  return (
    <article
      aria-labelledby={titleId}
      className={cn(
        "grid gap-3 md:grid-cols-[minmax(0,12rem)_minmax(0,1fr)] md:gap-5 xl:grid-cols-[minmax(0,14rem)_minmax(0,1fr)]",
        className,
      )}
    >
      <div className="flex flex-col gap-1 md:pt-2">
        <h2 id={titleId} className="text-heading">
          {title}
        </h2>
        {description ? (
          <div className="flex flex-col gap-2 text-sm leading-relaxed text-muted-foreground">
            {description}
          </div>
        ) : null}
        {aside}
      </div>
      <div
        data-slot="card"
        className="flex min-w-0 flex-col overflow-hidden rounded-lg border bg-card text-card-foreground shadow-card"
      >
        {children}
      </div>
    </article>
  );
}

export function SettingsSections({ children }: { children: ReactNode }) {
  return (
    <div className="flex flex-col gap-5 md:gap-0 md:divide-y md:[&>*]:py-5 md:[&>*:first-child]:pt-0 md:[&>*:last-child]:pb-0">
      {children}
    </div>
  );
}
