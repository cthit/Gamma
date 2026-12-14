import { Code } from "@connectrpc/connect";
import { MutationCache } from "@tanstack/react-query";
import { hasDeparted } from "@/lib/document-left";
import { failureMessage, fieldErrors, hasCode, isQuietFailure } from "@/lib/rpc";
import { shownPage, toast } from "@/lib/toast";

export interface FailureMeta {
  [key: string]: unknown;
  shownInPlace?: (error: unknown) => boolean;
}

declare module "@tanstack/react-query" {
  interface Register {
    mutationMeta: FailureMeta;
  }
}

export const everyFailureShownInPlace: FailureMeta = { shownInPlace: () => true };

export const fieldFailuresShownInPlace: FailureMeta = {
  shownInPlace: (error) => Object.keys(fieldErrors(error)).length > 0,
};

export const failuresShownInPlaceButStale: FailureMeta = {
  shownInPlace: (error) => !hasCode(error, Code.Aborted),
};

const owned = new WeakSet<object>();

export function tellFailure(error: unknown, page?: string): void {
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

export function createMutationCache(): MutationCache {
  const pages = new WeakMap<object, string>();
  const observers = new WeakMap<object, number>();
  const cache = new MutationCache({
    onMutate: (_variables, mutation) => {
      pages.set(mutation, shownPage());
    },
    onError: (error, _variables, _context, mutation) => {
      if (isQuietFailure(error)) {
        return;
      }
      const shown =
        (observers.get(mutation) ?? 0) > 0 && mutation.meta?.shownInPlace?.(error) === true;
      if (shown) {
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
