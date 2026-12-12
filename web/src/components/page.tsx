import { Link } from "@tanstack/react-router";
import { ArrowLeft } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

/**
 * A page in the signed in layout: its header, an optional toolbar and the content, in one column
 * that starts at the same left edge as the title.
 *
 * - `width="full"` for lists, tables and overviews; `"narrow"` for forms, settings and details.
 * - `toolbar` is a row under the header for search, filters and tabs (see `Toolbar`).
 */
export function Page({
  title,
  titleId,
  description,
  actions,
  leading,
  back,
  toolbar,
  width = "full",
  className,
  children,
}: {
  title: ReactNode;
  titleId?: string;
  description?: ReactNode;
  actions?: ReactNode;
  leading?: ReactNode;
  back?: BackLink | undefined;
  toolbar?: ReactNode;
  width?: "full" | "narrow";
  className?: string;
  children?: ReactNode;
}) {
  return (
    <div
      className={cn(
        "flex w-full min-w-0 flex-col gap-4 sm:gap-5",
        width === "narrow" && "max-w-narrow",
        className,
      )}
    >
      <PageHeader
        title={title}
        titleId={titleId}
        description={description}
        actions={actions}
        leading={leading}
        back={back}
      />
      {toolbar}
      {children}
    </div>
  );
}

export interface BackLink {
  /** A path of the app, such as "/groups". */
  to: string;
  label: string;
  search?: Record<string, string> | undefined;
}

/**
 * The title row of a page: an optional link back up, the title with its description, and actions
 * on the right on the same baseline. On narrow screens the actions wrap under the title.
 */
export function PageHeader({
  title,
  titleId,
  description,
  actions,
  leading,
  back,
  className,
}: {
  title: ReactNode;
  titleId?: string | undefined;
  description?: ReactNode;
  actions?: ReactNode;
  leading?: ReactNode;
  back?: BackLink | undefined;
  className?: string;
}) {
  return (
    <header className={cn("flex flex-col gap-2", className)}>
      {back ? (
        <Link
          to={back.to}
          search={back.search ?? {}}
          className="-ml-1 inline-flex min-h-6 w-fit items-center gap-1 rounded-sm px-1 text-meta font-medium text-muted-foreground transition-colors hover:text-foreground"
        >
          <ArrowLeft aria-hidden className="size-3.5" />
          {back.label}
        </Link>
      ) : null}
      <div className="flex flex-wrap items-center justify-between gap-x-6 gap-y-3">
        <div className="flex min-w-0 items-center gap-4">
          {leading}
          <div className="flex min-w-0 flex-col gap-0.5">
            <h2 id={titleId} className="text-title wrap-break-word">
              {title}
            </h2>
            {description ? (
              <div className="min-w-0 max-w-prose text-sm leading-5 wrap-break-word text-muted-foreground">
                {description}
              </div>
            ) : null}
          </div>
        </div>
        {actions ? (
          <div className="flex min-w-0 flex-wrap items-center gap-2">{actions}</div>
        ) : null}
      </div>
    </header>
  );
}
