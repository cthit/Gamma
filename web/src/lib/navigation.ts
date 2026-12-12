import { useBlocker, type AnyRouter, type RouterHistory } from "@tanstack/react-router";

export function entryOf(location: {
  href: string;
  state: { __TSR_key?: string | undefined };
}): string {
  return location.state.__TSR_key ?? location.href;
}

let generation = 0;

export function watchNavigations(history: RouterHistory): void {
  let entry = entryOf(history.location);
  history.subscribe(({ location }) => {
    const next = entryOf(location);
    if (next !== entry) {
      entry = next;
      generation += 1;
    }
  });
}

export function currentNavigation(): number {
  return generation;
}

function settled(router: AnyRouter): boolean {
  const shown = router.state.resolvedLocation;
  return shown !== undefined && entryOf(shown) === entryOf(router.latestLocation);
}

export function stillHere(router: AnyRouter): () => boolean {
  const navigation = generation;
  return () => generation === navigation && settled(router);
}

const blockedListeners = new Set<() => void>();

export function useBlockWhile(shouldBlock: () => boolean) {
  useBlocker({
    shouldBlockFn: () => {
      const blocked = shouldBlock();
      if (blocked) {
        for (const listener of [...blockedListeners]) {
          listener();
        }
      }
      return blocked;
    },
    enableBeforeUnload: shouldBlock,
    withResolver: false,
  });
}

export async function settleNavigation(navigate: () => Promise<void>): Promise<"done" | "blocked"> {
  const listeners: (() => void)[] = [];
  const blocked = new Promise<"blocked">((resolve) => {
    const listener = () => {
      resolve("blocked");
    };
    listeners.push(listener);
    blockedListeners.add(listener);
  });
  try {
    return await Promise.race([navigate().then(() => "done" as const), blocked]);
  } finally {
    for (const listener of listeners) {
      blockedListeners.delete(listener);
    }
  }
}
