import type { ReactNode } from "react";
import { cn } from "@/lib/utils";

/**
 * The buttons of a form that is not in a card: aligned right, primary last, and full width and
 * stacked (primary on top) on narrow screens. In a card, put them in its `CardFooter` instead.
 */
export function FormActions({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <div
      className={cn(
        "flex flex-col-reverse gap-2 sm:flex-row sm:flex-wrap sm:items-center sm:justify-end [&>*]:max-sm:w-full",
        className,
      )}
    >
      {children}
    </div>
  );
}

/** Fields of a form, label above each field, in one column or two on wide screens. */
export function FormFields({
  columns = 1,
  children,
  className,
}: {
  columns?: 1 | 2;
  children: ReactNode;
  className?: string;
}) {
  return (
    <div className={cn("grid gap-x-4 gap-y-5", columns === 2 && "sm:grid-cols-2", className)}>
      {children}
    </div>
  );
}
