import { useRouter } from "@tanstack/react-router";
import { createContext, use, useEffect, useRef, useState } from "react";
import { tellFailure } from "@/lib/failures";
import { settleNavigation, stillHere } from "@/lib/navigation";
import { shownPage } from "@/lib/toast";

export interface BusyScopeHandle {
  busy: boolean;
  run: (action: (context: ActionContext) => Promise<unknown>) => Promise<ActionResult>;
}

export type ActionResult = "done" | "failed" | "busy";

export interface ActionContext {
  shown: () => boolean;
  leadTo: (navigate: () => Promise<void>) => Promise<boolean>;
}

export const ScopeContext = createContext<BusyScopeHandle | undefined>(undefined);

export const BusyContext = createContext(false);

export function useBusy(): boolean {
  return use(BusyContext);
}

function useMounted(): { readonly current: boolean } {
  const mountedRef = useRef(false);
  useEffect(() => {
    mountedRef.current = true;
    return () => {
      mountedRef.current = false;
    };
  }, []);
  return mountedRef;
}

export function useActionStart(): () => ActionContext {
  const router = useRouter();
  const mountedRef = useMounted();
  return () => {
    const here = stillHere(router);
    const shown = () => mountedRef.current && here();
    return {
      shown,
      leadTo: async (navigate) => shown() && (await settleNavigation(navigate)) === "done",
    };
  };
}

export function useOwnScope(onBusyChange?: (busy: boolean) => void): BusyScopeHandle {
  const [busy, setBusy] = useState(false);
  const runningRef = useRef(false);
  const start = useActionStart();

  function setRunning(value: boolean) {
    runningRef.current = value;
    setBusy(value);
    onBusyChange?.(value);
  }

  async function run(action: (context: ActionContext) => Promise<unknown>): Promise<ActionResult> {
    if (runningRef.current) {
      return "busy";
    }
    const page = shownPage();
    const context = start();
    setRunning(true);
    try {
      await action(context);
      return "done";
    } catch (error) {
      tellFailure(error, page);
      return "failed";
    } finally {
      setRunning(false);
    }
  }

  return { busy, run };
}

export function useBusyScope(): BusyScopeHandle {
  const own = useOwnScope();
  return use(ScopeContext) ?? own;
}
