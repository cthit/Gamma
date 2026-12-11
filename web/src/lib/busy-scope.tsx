import { use, type ReactNode } from "react";
import { BusyContext, ScopeContext, useOwnScope, type BusyScopeHandle } from "@/lib/busy";

/**
 * A busy scope around a step of a page or a card (see BusyScopeHandle): `scope` from useBusyScope,
 * or a new one. Disables everything in it while one of its actions runs, but lays nothing out itself.
 * `onBusyChange` is told when it starts and stops being busy, such as a dialog that can't be closed
 * meanwhile.
 *
 * A scope in another one, such as a dialog's in a card's, is disabled while the one around it is
 * busy too: a scope never shows its controls as usable while an action around them runs.
 */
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
