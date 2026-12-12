import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

/**
 * A titled part of a page, such as the alumni on the groups page: a heading with an optional
 * description and actions, and its content under it.
 */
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
    <section aria-labelledby={titleId} className={cn("flex flex-col gap-3", className)}>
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

/**
 * A settings section, like GitHub's or Vercel's: on wide screens the title and description in a
 * column on the left and the card on the right; stacked on narrow ones. It is an `<article>` with
 * a level 2 heading, like a `Card`, so it is found the same way. Put `CardContent` and
 * `CardFooter` in it.
 */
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
  /** More under the description, such as a status badge. */
  aside?: ReactNode;
  className?: string;
  children: ReactNode;
}) {
  return (
    <article
      aria-labelledby={titleId}
      className={cn(
        "grid gap-3 md:grid-cols-[minmax(0,14rem)_minmax(0,1fr)] md:gap-7 xl:grid-cols-[minmax(0,16rem)_minmax(0,1fr)]",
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

/** Sections of a settings page, separated by rules on wide screens. */
export function SettingsSections({ children }: { children: ReactNode }) {
  return (
    <div className="flex flex-col gap-8 md:gap-0 md:divide-y md:[&>*]:py-8 md:[&>*:first-child]:pt-0 md:[&>*:last-child]:pb-0">
      {children}
    </div>
  );
}
