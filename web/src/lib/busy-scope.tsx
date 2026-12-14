import { use, type ReactNode } from "react";
import { BusyContext, ScopeContext, useOwnScope, type BusyScopeHandle } from "@/lib/busy";

export function BusyScope({
  scope,
  onBusyChange,
  children,
}: {
  scope?: BusyScopeHandle | undefined;
  onBusyChange?: ((busy: boolean) => void) | undefined;
  children: ReactNode;
}) {
  const own = useOwnScope(onBusyChange);
  const shown = scope ?? own;
  const busy = use(BusyContext) || shown.busy;
  return (
    <ScopeContext value={shown}>
      <fieldset disabled={busy} className="contents">
        <BusyContext value={busy}>{children}</BusyContext>
      </fieldset>
    </ScopeContext>
  );
}
