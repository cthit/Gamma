import type { ComponentProps } from "react";
import { Button } from "@/components/ui/button";
import { useBusy, useBusyScope, type ActionContext } from "@/lib/busy";

export function ActionButton({
  action,
  ...props
}: Omit<ComponentProps<typeof Button>, "onClick" | "type" | "asChild"> & {
  action: (context: ActionContext) => Promise<unknown>;
}) {
  const { busy, run } = useBusyScope();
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
