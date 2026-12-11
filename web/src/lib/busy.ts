import { useRouter } from "@tanstack/react-router";
import { createContext, use, useEffect, useRef, useState } from "react";
import { tellFailure } from "@/lib/failures";
import { settleNavigation, stillHere } from "@/lib/navigation";
import { shownPage } from "@/lib/toast";

/**
 * A busy scope: a step of a page or a card, whose actions are done one at a time. While one of them
 * runs, from the click until everything it does is done, loading again what it changed and leaving
 * the page included, every control of the scope is disabled: its form, the buttons of its footer
 * and anything else in it. So nothing can start meanwhile that the action would undo or overtake,
 * such as an upload while a removal is under way, or cancelling a step while it saves.
 *
 * An RpcForm's save is an action of the nearest scope, and so is anything run with useBusyScope's
 * `run`. Without a scope around it, an RpcForm is a scope of its own.
 */
export interface BusyScopeHandle {
  /** Whether an action of the scope runs. */
  busy: boolean;
  /**
   * Runs `action` as the scope's action, unless one runs already: then it does nothing, as a second
   * click on a disabled control would. A failure is told (see lib/failures.ts), wherever the user
   * is by then. Settles once the action is done, with how it ended.
   */
  run: (action: (context: ActionContext) => Promise<unknown>) => Promise<ActionResult>;
}

/** How an action ended: done, failed, or not run as another one ran. */
export type ActionResult = "done" | "failed" | "busy";

/** What an action is told while it runs. */
export interface ActionContext {
  /**
   * Whether the user is still where the action was started: its component is on the page, and no
   * navigation has started since, not even one whose page is still loading while this one is still
   * on the screen, nor one that came back to this page with the back button (see stillHere). Only
   * then may it lead the user anywhere, such as to the list after deleting: a user who has chosen
   * to go elsewhere goes there.
   */
  shown: () => boolean;
  /**
   * Leads the user elsewhere with `navigate`, a navigation of the router, only while `shown()`.
   * Settles once the page it leads to is shown, or once the page keeps the user from leaving, such
   * as while a new token is made on it (see useKeepOnPage): with whether the user was led there.
   */
  leadTo: (navigate: () => Promise<void>) => Promise<boolean>;
}

/** The busy scope around a component (see BusyScope). */
export const ScopeContext = createContext<BusyScopeHandle | undefined>(undefined);

/** Whether the scope around a control is busy (see useBusy). */
export const BusyContext = createContext(false);

/**
 * Whether the scope that a control is in runs an action. Its fieldset disables its buttons, fields
 * and other form controls meanwhile; a control that it doesn't, such as a link that cancels or the
 * popup of a picker, uses this to do nothing until the action is done.
 */
export function useBusy(): boolean {
  return use(BusyContext);
}

/** Whether the component that calls it is on the page, for callbacks to read. */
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

/**
 * Starts what an action is told (see ActionContext), for an action of the component that calls it
 * that starts now: whether the user is still where it started, and leading them elsewhere only
 * then. Every action that leads the user anywhere afterwards is told this, whether run by a busy
 * scope or as a call of useSecretMutation, so a late answer never overrides where the user went.
 */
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

/** A scope of its own, owned by the component that calls it. */
export function useOwnScope(onBusyChange?: (busy: boolean) => void): BusyScopeHandle {
  const [busy, setBusy] = useState(false);
  // Set at once, for a second click before the next render.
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

/**
 * The busy scope that the calling component is in, to run its actions in (see BusyScopeHandle), or
 * else one of its own. A card that is a scope is rendered in a BusyScope (lib/busy-scope.tsx), so
 * that everything in it joins it, and so is a component that holds a card and runs its actions.
 */
export function useBusyScope(): BusyScopeHandle {
  const own = useOwnScope();
  return use(ScopeContext) ?? own;
}
