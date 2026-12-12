import type { ContextValues } from "@connectrpc/connect";
import { useRouter, type AnyRouter } from "@tanstack/react-router";
import { useEffect, useRef, useState, useSyncExternalStore } from "react";
import { hasDeparted, onDocumentLeft } from "@/lib/document-left";
import { entryOf, settleNavigation, useBlockWhile } from "@/lib/navigation";
import { isQuietFailure, isSignInStep, keptCall, mayPassOnRetry } from "@/lib/rpc";
import { toast } from "@/lib/toast";

interface HandOver {
  key: string;
  path: string;
  value: unknown;
  what: string;
  failedAt?: string | undefined;
  stop: () => void;
}

let handedOver: HandOver | undefined;

const handOverListeners = new Set<() => void>();

function changed() {
  for (const listener of [...handOverListeners]) {
    listener();
  }
}

function forget() {
  if (handedOver === undefined) {
    return;
  }
  handedOver.stop();
  handedOver = undefined;
  changed();
}

function tellLost(what: string) {
  toast.error(`The new ${what} was not shown, and can't be shown again. Make a new one.`);
}

const takers = new Map<string, Set<(value: unknown) => void>>();

function giveToShown(handOver: HandOver) {
  const shown = takers.get(handOver.key);
  if (shown === undefined || shown.size === 0) {
    return;
  }
  for (const take of shown) {
    take(handOver.value);
  }
  forget();
}

function afterFailure(error: unknown): "keep" | "forget" | "lose" {
  if (mayPassOnRetry(error)) {
    return "keep";
  }
  if (isSignInStep(error) || isQuietFailure(error)) {
    return "forget";
  }
  return "lose";
}

export async function openWithCredentials(
  router: AnyRouter,
  { key, path, value, what }: { key: string; path: string; value: unknown; what: string },
  open: () => Promise<void>,
): Promise<void> {
  forget();
  if (hasDeparted()) {
    return;
  }
  let arrived = false;
  const current: HandOver = {
    key,
    path,
    value,
    what,
    stop: () => {
      stopResolved();
      stopNavigate();
    },
  };
  const stopResolved = router.subscribe("onResolved", ({ toLocation }) => {
    if (handedOver !== current || arrived) {
      return;
    }
    const atPage =
      toLocation.pathname === path &&
      (current.failedAt === undefined || current.failedAt === entryOf(toLocation));
    const failed = router.state.matches.find((match) => match.status !== "success");
    if (!atPage) {
      forget();
    } else if (failed === undefined) {
      arrived = true;
      giveToShown(current);
    } else {
      switch (afterFailure(failed.error)) {
        case "keep":
          current.failedAt = entryOf(toLocation);
          changed();
          break;
        case "forget":
          forget();
          break;
        case "lose":
          forget();
          tellLost(what);
      }
    }
  });
  const stopNavigate = router.subscribe("onBeforeNavigate", ({ toLocation }) => {
    if (arrived || (current.failedAt !== undefined && entryOf(toLocation) !== current.failedAt)) {
      forget();
    }
  });
  handedOver = current;
  changed();
  let ended: "done" | "blocked";
  try {
    ended = await settleNavigation(open);
  } catch (error) {
    if (handedOver === current) {
      forget();
    }
    throw error;
  }
  if (ended === "blocked" && handedOver === current) {
    forget();
    tellLost(what);
  }
}

export function useKeptCredentials(): { what: string } | undefined {
  const router = useRouter();
  const what = useSyncExternalStore(
    (listener) => {
      handOverListeners.add(listener);
      return () => {
        handOverListeners.delete(listener);
      };
    },
    () => {
      const kept = handedOver;
      return kept?.failedAt !== undefined && kept.failedAt === entryOf(router.state.location)
        ? kept.what
        : undefined;
    },
  );
  return what === undefined ? undefined : { what };
}

export function useOneTimeCredentials<T>(key: string) {
  const [credentials, setCredentials] = useState<T | undefined>(() =>
    handedOver?.key === key ? (handedOver.value as T) : undefined,
  );
  useEffect(() => {
    if (handedOver?.key === key) {
      forget();
    }
    const take = (value: unknown) => {
      setCredentials(value as T);
    };
    let shown = takers.get(key);
    if (shown === undefined) {
      shown = new Set();
      takers.set(key, shown);
    }
    shown.add(take);
    return () => {
      shown.delete(take);
      if (shown.size === 0) {
        takers.delete(key);
      }
    };
  }, [key, setCredentials]);
  return [credentials, setCredentials] as const;
}

export function useKeepOnPage() {
  const router = useRouter();
  const pendingRef = useRef(0);
  useBlockWhile(() => pendingRef.current > 0);
  return {
    keep: async <Input, Output>(
      mutation: {
        mutateKept: (input: Input, contextValues: ContextValues) => Promise<Output>;
      },
      input: Input,
    ): Promise<Output> => {
      pendingRef.current += 1;
      let released = false;
      const release = () => {
        if (!released) {
          released = true;
          pendingRef.current -= 1;
        }
      };
      try {
        return await mutation.mutateKept(input, keptCall(release));
      } finally {
        release();
      }
    },
    deliver: <T>(
      shown: boolean,
      show: (value: T) => void,
      handOver: { key: string; path: string; value: T; what: string },
    ) => {
      if (hasDeparted()) {
        return;
      }
      if (shown) {
        show(handOver.value);
      } else {
        handOverLater(router, handOver);
      }
    },
  };
}

let waiting:
  { ticket: object; key: string; path: string; value: unknown; what: string } | undefined;

onDocumentLeft(() => {
  forget();
  waiting = undefined;
});

function handOverLater(
  router: AnyRouter,
  { key, path, value, what }: { key: string; path: string; value: unknown; what: string },
) {
  if (hasDeparted()) {
    return;
  }
  const ticket = {};
  waiting = { ticket, key, path, value, what };
  toast.success(`A new ${what} was made after you left its page. It is shown once.`, {
    action: {
      label: "Show it",
      onClick: () => {
        const handOver = waiting;
        if (handOver?.ticket !== ticket) {
          tellLost(what);
          return;
        }
        waiting = undefined;
        void openWithCredentials(router, handOver, () => router.navigate({ href: path })).catch(
          () => undefined,
        );
      },
    },
    onDismiss: () => {
      if (waiting?.ticket !== ticket) {
        return;
      }
      waiting = undefined;
      tellLost(what);
    },
  });
}
