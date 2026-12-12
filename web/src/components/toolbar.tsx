import { Search } from "lucide-react";
import type * as React from "react";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/utils";

/**
 * The row under a page's header: search, filters or tabs on the left, secondary actions on the
 * right. On narrow screens the two sides stack.
 */
export function Toolbar({
  children,
  actions,
  className,
}: {
  children?: React.ReactNode;
  actions?: React.ReactNode;
  className?: string;
}) {
  return (
    <div
      className={cn(
        "flex min-w-0 flex-col gap-3 sm:flex-row sm:flex-wrap sm:items-center sm:justify-between",
        className,
      )}
    >
      <div className="flex min-w-0 flex-col gap-3 sm:flex-row sm:flex-wrap sm:items-center">
        {children}
      </div>
      {actions ? <div className="flex flex-wrap items-center gap-2">{actions}</div> : null}
    </div>
  );
}

/** A search box with a magnifying glass, for a toolbar. Give it an `aria-label`. */
export function SearchInput({
  className,
  customClear,
  ...props
}: React.ComponentProps<"input"> & { customClear?: boolean }) {
  return (
    <div className={cn("relative w-full min-w-0 sm:w-72", className)}>
      <Search
        aria-hidden
        className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground"
      />
      <Input
        type="search"
        autoComplete="off"
        spellCheck={false}
        className={cn(
          "pl-9",
          customClear && "pr-10 [&::-webkit-search-cancel-button]:appearance-none",
        )}
        {...props}
      />
    </div>
  );
}

/**
 * Links that pick one view of a page, such as the type of groups shown, styled as a segmented
 * control. The current one has `aria-current="page"`.
 */
export function SegmentedNav({
  label,
  children,
  className,
}: {
  label: string;
  children: React.ReactNode;
  className?: string;
}) {
  return (
    // One line that scrolls sideways inside itself on narrow screens, never the page.
    <nav aria-label={label} className={cn("max-w-full overflow-x-auto", className)}>
      <ul className="flex w-max gap-1 rounded-lg border bg-card p-1 shadow-card">{children}</ul>
    </nav>
  );
}

/** The classes of a link in a `SegmentedNav`. */
export const segmentClass =
  "inline-flex min-h-8 max-w-full items-center rounded-md px-3 text-sm font-medium text-muted-foreground transition-colors duration-150 hover:text-foreground aria-[current=page]:bg-primary-soft aria-[current=page]:text-primary-text wrap-anywhere max-sm:min-h-10";
