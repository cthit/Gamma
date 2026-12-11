import type { ContextValues } from "@connectrpc/connect";
import { useRouter, type AnyRouter } from "@tanstack/react-router";
import { useEffect, useRef, useState, useSyncExternalStore } from "react";
import { hasDeparted, onDocumentLeft } from "@/lib/document-left";
import { entryOf, settleNavigation, useBlockWhile } from "@/lib/navigation";
import { isQuietFailure, isSignInStep, keptCall, mayPassOnRetry } from "@/lib/rpc";
import { toast } from "@/lib/toast";

/*
 * Secrets and tokens are only shown once, right after they are created or reset, and so is the
 * recovery link of an account. Gamma only keeps their hashes, so they can't be fetched again. A
 * page that creates them hands them over to the page that shows them in memory only, for the one
 * navigation to that page: reloading or leaving the page forgets them, and so does that
 * navigation ending anywhere else. Should that page fail to load in a way that loading it again
 * can help, such as when Gamma can't be reached for a moment, they are kept while the user stays,
 * for the error to offer to load the page again and show them; failing in any other way, they are
 * forgotten, and the user told, but for a sign-in step, which the user is sent to. They are never put
 * in a message, the url or any storage, and are forgotten as the document is left, with the page that
 * shows them, so that the back button can't show them again from the browser's back-forward cache;
 * none arrives or is handed over afterwards (see lib/document-left.ts).
 */
interface HandOver {
  key: string;
  path: string;
  value: unknown;
  /** What it is, for the user, such as "api key token". */
  what: string;
  /**
   * The history entry of the page it is for, once its navigation has ended there without loading
   * the page: it is kept for loading that page again, and forgotten on any other navigation.
   */
  failedAt?: string | undefined;
  /** Stops listening to the router. */
  stop: () => void;
}

let handedOver: HandOver | undefined;

/** Told when the handover changes, for the error of a page that failed to load (see below). */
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

/** Tells the user that new credentials were never shown, and are gone for good. */
function tellLost(what: string) {
  toast.error(`The new ${what} was not shown, and can't be shown again. Make a new one.`);
}

/** The pages on the screen that show credentials, by key, to take those handed over to them. */
const takers = new Map<string, Set<(value: unknown) => void>>();

/** Gives a handover to the page on the screen that shows it, if there is one. */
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

/**
 * What becomes of credentials whose page failed to load with `error`: kept for loading it again
 * when that may help, such as when Gamma could not be reached; forgotten quietly when the page
 * needs a sign-in step, which the user goes to, and nothing could show them afterwards; else
 * forgotten, and the user told, such as when the new item was deleted meanwhile, whichever
 * component the page shows the error with.
 */
function afterFailure(error: unknown): "keep" | "forget" | "lose" {
  if (mayPassOnRetry(error)) {
    return "keep";
  }
  if (isSignInStep(error) || isQuietFailure(error)) {
    return "forget";
  }
  return "lose";
}

/**
 * Opens the page at `path` with `open`, handing `value` over to it under `key` (such as a client's
 * id). Only that navigation's page can take it: should the navigation end at another page, the
 * credentials are forgotten, and so they are once any later navigation starts. Should it end at the
 * page, but the page fail to load, what becomes of them depends on its error (see afterFailure):
 * kept until the user goes anywhere else, for the page's error to offer to load it again (see
 * useKeptCredentials), only when that may help. Settles once the page is shown, or once the page
 * that is shown keeps the user from leaving it (see useKeepOnPage): then the credentials are
 * forgotten at once, and the user is told so. Once the document is left, nothing is handed over.
 */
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
      // The page has taken the credentials as it rendered, or takes them now if it was on the
      // screen already.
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
    // This navigation's own start comes first, and loading the page again after it failed stays
    // on its entry.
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
    // The page they are for was never opened, and nothing else may wait for them.
    forget();
    tellLost(what);
  }
}

/**
 * What was handed over to the page on the screen whose navigation ended at it without loading it,
 * in a way that loading it again may help (see afterFailure): its error offers to load it again,
 * which then shows them. Undefined if nothing waits for it.
 */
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

/**
 * The credentials handed over to the page for `key`, and a setter for credentials reset later.
 * They are gone with the page as the document is left (see lib/document-left.ts).
 */
export function useOneTimeCredentials<T>(key: string) {
  const [credentials, setCredentials] = useState<T | undefined>(() =>
    handedOver?.key === key ? (handedOver.value as T) : undefined,
  );
  useEffect(() => {
    if (handedOver?.key === key) {
      forget();
    }
    // Credentials handed over later, while the page is on the screen, such as with "Show it"
    // while already on their page (see handOverLater).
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

/**
 * Keeps the user on the page while calls run whose answer is shown once, such as resetting a token:
 * the old one is revoked as the call is made, and the new one would be dropped with a page that is
 * left, so nobody would have it. Links and the back button do nothing meanwhile, and leaving in any
 * other way, such as reloading, or a page that Gamma sends the user to as it answers another call,
 * asks first. Make each such call with `keep`.
 *
 * A call that Gamma answers with a sign-in step, or with loading the page again for a new token,
 * was refused before it did anything, so nothing was made: its own keep ends as the page goes to
 * the step, which then neither asks nor is stopped by it (see keptCall). Any other keep still
 * keeps the user.
 *
 * Should the page be gone all the same once the answer arrives, `deliver` hands it over for the
 * user to come back to (see handOverLater); otherwise it gives it to `show`, on the page. Once the
 * document is left, it does neither: the call was aborted as it was, and nothing is kept.
 */
export function useKeepOnPage() {
  const router = useRouter();
  const pendingRef = useRef(0);
  useBlockWhile(() => pendingRef.current > 0);
  return {
    keep: async <Input, Output>(
      // A useSecretMutation, as only secrets are shown once (see lib/secret-mutation.ts).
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

/**
 * Credentials that arrived for a page that the user had left, until they go back to it. `ticket`
 * is what the message that offers to go back holds of them, to look them up while they are kept.
 */
let waiting:
  { ticket: object; key: string; path: string; value: unknown; what: string } | undefined;

onDocumentLeft(() => {
  forget();
  waiting = undefined;
});

/**
 * Hands over credentials that arrived once the user had left the page that asked for them: a
 * message offers to go back to the page, which then shows them once. Dismissing the message, or
 * going anywhere else, forgets them, and the user is told to make new ones. The message never holds
 * them: its action looks them up by their ticket, and finds them only while they are kept. Once the
 * document is left, nothing is handed over.
 */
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
          // Forgotten meanwhile, such as by another one that arrived.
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
