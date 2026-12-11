import type { LucideIcon } from "lucide-react";
import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

/**
 * Nothing to show, or a message in place of a page: a calm icon, a title, a line of text and an
 * action. `size="page"` centres it in the content area (errors, not found); `"inline"` fits it in a
 * card or list ("no clients yet").
 */
export function EmptyState({
  icon: Icon,
  title,
  titleAs: Title = "h2",
  children,
  action,
  size = "inline",
  className,
}: {
  icon?: LucideIcon | undefined;
  title?: ReactNode;
  titleAs?: "h2" | "h3" | "p";
  children?: ReactNode;
  action?: ReactNode;
  size?: "inline" | "page";
  className?: string;
}) {
  return (
    <div
      className={cn(
        "flex flex-col items-center gap-3 text-center",
        size === "page" ? "mx-auto w-full max-w-md py-12 sm:py-20" : "px-4 py-10",
        className,
      )}
    >
      {Icon ? (
        <div
          className={cn(
            "mb-1 grid place-items-center rounded-full border bg-card text-muted-foreground shadow-card",
            size === "page" ? "size-14" : "size-11",
          )}
        >
          <Icon aria-hidden className={size === "page" ? "size-6" : "size-5"} />
        </div>
      ) : null}
      {title ? (
        <Title className={cn(size === "page" ? "text-title" : "text-heading")}>{title}</Title>
      ) : null}
      {children ? (
        <div className="flex max-w-prose flex-col items-center gap-3 text-muted-foreground">
          {children}
        </div>
      ) : null}
      {action ? <div className="mt-2 flex flex-wrap justify-center gap-2">{action}</div> : null}
    </div>
  );
}
