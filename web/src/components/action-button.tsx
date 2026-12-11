import type { ComponentProps } from "react";
import { Button } from "@/components/ui/button";
import { useBusy, useBusyScope, type ActionContext } from "@/lib/busy";

/**
 * A button that does something on its own, outside a form's save, such as cancelling a step: an
 * action of the busy scope it is in (see lib/busy.ts), such as its card's or its form's. It is
 * disabled while any action of the scope runs, and the scope while it does, until everything that
 * `action` does is done.
 */
export function ActionButton({
  action,
  ...props
}: Omit<ComponentProps<typeof Button>, "onClick" | "type" | "asChild"> & {
  action: (context: ActionContext) => Promise<unknown>;
}) {
  const { busy, run } = useBusyScope();
  // Also while a scope around its own is busy (see BusyScope).
  const around = useBusy();
  return (
    <Button
      {...props}
      disabled={busy || around || props.disabled}
      onClick={() => {
        void run(action);
      }}
    />
  );
}
