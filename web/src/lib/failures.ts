import { Code } from "@connectrpc/connect";
import { MutationCache } from "@tanstack/react-query";
import { hasDeparted } from "@/lib/document-left";
import { failureMessage, fieldErrors, hasCode, isQuietFailure } from "@/lib/rpc";
import { shownPage, toast } from "@/lib/toast";

/**
 * Who tells the user that something failed. There is one owner for every failure, so that it is
 * told once, and always:
 *
 * - A failed call of a mutation is the MutationCache's (see createMutationCache): while a component
 *   that shows it in place is on the page, such as a form showing it next to its fields, that
 *   component shows it; otherwise, also once the user has left that component, it is told in a
 *   message, once.
 * - Anything else that fails, such as loading a page again after a save, is told in a message by
 *   whoever waited for it, with tellFailure.
 * - What the user moved on from is told by nobody (see isQuietFailure).
 *
 * So nothing tells a mutation's failure itself: no onError option of useMutation, and no message
 * of its own from a catch (lint forbids both). A catch hands what it caught to tellFailure, which
 * leaves a mutation's failure to the MutationCache.
 */

/** What a mutation's `meta` says about its failures. */
export interface FailureMeta {
  // TanStack Query takes a meta that is a Record<string, unknown>.
  [key: string]: unknown;
  /**
   * Whether a component shows this failure in place while it is on the page, from the mutation's
   * error: a form that shows it at its fields or under them, or a card that shows it in an alert.
   * Without it, every failure is told in a message.
   */
  shownInPlace?: (error: unknown) => boolean;
}

declare module "@tanstack/react-query" {
  interface Register {
    mutationMeta: FailureMeta;
  }
}

/** The failure of a mutation is shown in place whatever it is, while it is on the page. */
export const everyFailureShownInPlace: FailureMeta = { shownInPlace: () => true };

/**
 * The failure of a mutation is shown in place when it is about fields, at the fields, while the
 * form is on the page. Any other failure is told in a message, such as a change that someone else
 * made meanwhile, with Reload.
 */
export const fieldFailuresShownInPlace: FailureMeta = {
  shownInPlace: (error) => Object.keys(fieldErrors(error)).length > 0,
};

/**
 * The failure of a mutation is shown in place unless it is a change that someone else made
 * meanwhile: that is told in a message, with Reload.
 */
export const failuresShownInPlaceButStale: FailureMeta = {
  shownInPlace: (error) => !hasCode(error, Code.Aborted),
};

/** The failures that have been told, or that belong to a mutation (see tellFailure). */
const owned = new WeakSet<object>();

/**
 * Tells the user that something failed, in a message, once: a failure that was told already, or
 * that is a mutation's, which the MutationCache tells or leaves to the component that shows it, is
 * not told again. `page` is the page that what failed was done from, offered to be reloaded while it
 * is shown, when the failure is a change that someone else made meanwhile.
 */
export function tellFailure(error: unknown, page?: string): void {
  // Nothing is told once the document is left, such as a call that was aborted as it was.
  if (isQuietFailure(error) || hasDeparted()) {
    return;
  }
  if (typeof error === "object" && error !== null) {
    if (owned.has(error)) {
      return;
    }
    owned.add(error);
  }
  toast.error(failureMessage(error), {
    reload: hasCode(error, Code.Aborted) ? page : undefined,
  });
}

/**
 * The MutationCache of the app, which tells the failure of every mutation that no component on the
 * page shows in place (see FailureMeta). A component shows it only while it observes the
 * mutation: from the call it made until it is gone from the page, or makes another call.
 */
export function createMutationCache(): MutationCache {
  // The page each mutation was made from, to offer to reload it.
  const pages = new WeakMap<object, string>();
  // How many components observe each mutation.
  const observers = new WeakMap<object, number>();
  const cache = new MutationCache({
    onMutate: (_variables, mutation) => {
      pages.set(mutation, shownPage());
    },
    onError: (error, _variables, _context, mutation) => {
      if (isQuietFailure(error)) {
        // The user moved on: nothing is told, nor shown in place.
        return;
      }
      const shown =
        (observers.get(mutation) ?? 0) > 0 && mutation.meta?.shownInPlace?.(error) === true;
      if (shown) {
        // The component shows it: nobody tells it in a message, not even once it is gone.
        owned.add(error);
      } else {
        tellFailure(error, pages.get(mutation));
      }
    },
  });
  cache.subscribe((event) => {
    if (event.type === "observerAdded") {
      observers.set(event.mutation, (observers.get(event.mutation) ?? 0) + 1);
    } else if (event.type === "observerRemoved") {
      observers.set(event.mutation, Math.max(0, (observers.get(event.mutation) ?? 0) - 1));
    }
  });
  return cache;
}
