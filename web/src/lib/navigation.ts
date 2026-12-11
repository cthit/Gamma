import { useBlocker, type AnyRouter, type RouterHistory } from "@tanstack/react-router";

/*
 * Where the user is, and keeping them there. Every navigation of the app goes through the router's
 * history: a link, the back and forward buttons and a redirect each change its location, or else
 * the user stays where they are. The user is where they were only while the history has not changed
 * since, and the router is loading no other page.
 */

/** The history entry of a location: a new one for each navigation, the back button's included. */
export function entryOf(location: {
  href: string;
  state: { __TSR_key?: string | undefined };
}): string {
  return location.state.__TSR_key ?? location.href;
}

/**
 * How many navigations have started since the document was loaded: one more for every change of
 * the history's location, the back and forward buttons' included. Going back to an entry is a new
 * navigation, unlike the entry's key, which the back button restores, so whatever was bound to an
 * earlier visit of that entry stays over (see watchNavigations).
 */
let generation = 0;

/**
 * Counts the navigations of the router's `history` (see generation). Called once, as the app
 * starts. A navigation that the page keeps the user from (see useBlockWhile), such as the back
 * button, which the history then undoes, leaves them where they were, and is none.
 */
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

/** The navigation that is under way, or that the page shown was opened with (see generation). */
export function currentNavigation(): number {
  return generation;
}

/** Whether the router has shown the page of the history's location, and is loading no other. */
function settled(router: AnyRouter): boolean {
  const shown = router.state.resolvedLocation;
  return shown !== undefined && entryOf(shown) === entryOf(router.latestLocation);
}

/**
 * Whether the user is still where they are now: true until a navigation starts, whether a link, the
 * back button or a redirect, also while the page that it opens is still loading, and also once they
 * have come back with the back button. While the router loads another page, the page shown is still
 * on the screen, but the user has chosen to go elsewhere, so they aren't where they were either.
 * Should a navigation be under way now, they are there once it has opened its page.
 */
export function stillHere(router: AnyRouter): () => boolean {
  const navigation = generation;
  return () => generation === navigation && settled(router);
}

/** Told each time the page keeps the user from a navigation (see useBlockWhile). */
const blockedListeners = new Set<() => void>();

/**
 * Keeps the user on the page while `shouldBlock()`: links and the back button do nothing, and
 * leaving the document in any other way, such as reloading or a page that Gamma sends the user to,
 * asks first. A navigation that this keeps from happening settles for whoever waits for it with
 * settleNavigation.
 */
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

/**
 * Runs `navigate`, a navigation of the router, and settles once it is done, or once the page keeps
 * the user from it (see useBlockWhile): the router never settles a navigation that a blocker
 * stopped, so whoever waited for it, such as a busy scope, would wait forever.
 */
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
