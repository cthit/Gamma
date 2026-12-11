import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import { createQueryOptions } from "@connectrpc/connect-query";
import type { Query, QueryClient, QueryKey } from "@tanstack/react-query";
import { useState } from "react";
import { callFor, transport, type Load } from "@/lib/rpc";

export type { Load } from "@/lib/rpc";

/**
 * The query of a method, loaded for `load`: the same query that pages read with
 * `useSuspenseQuery`, whose calls tell Gamma whether they are a preload and which page they are
 * for (see loadContext in rpc.ts). Pages that show the query fetch it again as their own.
 */
export function loadQueryOptions<I extends DescMessage, O extends DescMessage>(
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  return {
    ...createQueryOptions(method, input, { transport }),
    queryFn: ({ signal }: { signal: AbortSignal }) => callFor(load, method, input, signal),
  };
}

/**
 * Loads data of a page, or uses what is already loaded, even when it is stale: links preload on
 * hover, and the page keeps its query fresh once it is shown.
 */
export function ensureQuery<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  return queryClient.query({ ...loadQueryOptions(load, method, input), staleTime: "static" });
}

/**
 * Loads data of a page anew when the page opens, never from what is already loaded or still
 * loading: for forms that save a whole list at once, which must start from what is saved now.
 *
 * A fetch of the query that is under way, such as a refetch of the page that is shown, may have
 * read the data before a change that was saved since, so it is cancelled instead of joined, and
 * whoever waits for it gets the answer of the new fetch. The route must not be preloaded
 * (`preload: false`): the router opens a page whose preload is still loading with the preload's
 * answer, without running the loader again.
 */
export function fetchFreshQuery<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  const options = loadQueryOptions(load, method, input);
  void queryClient.cancelQueries(
    { queryKey: options.queryKey, exact: true },
    { silent: true, revert: false },
  );
  return queryClient.query({ ...options, staleTime: 0 });
}

/**
 * Loads data in advance, if it isn't fresh, so the page that shows it opens complete. An error is
 * left for that page to load again and show.
 */
export async function prefetchQuery<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
): Promise<void> {
  try {
    await queryClient.query(loadQueryOptions(load, method, input));
  } catch {
    // The page that shows the data loads it again, and shows the error.
  }
}

/**
 * What a save made: a form shows it, and changes from it, until the query that shows what was saved
 * has caught up with it (see caughtUp), also when the query couldn't take the answer of the save or
 * fails to load again.
 */
export interface Saved {
  /** The version that the save gave what it changed, for a query that has versions. */
  version: number | undefined;
  /** When the answer was taken: a query without versions has caught up once loaded after it. */
  at: number;
}

/** The answer of a save, to show in a query that has versions (see showSaved). */
export interface SavedAnswer<T> {
  /** The version of what the query holds, if it holds what the save changed. */
  version: (data: T) => number | undefined;
  /** The version that the save gave what it changed. */
  saved: number;
  /**
   * "change" for an answer that is a change made to the version right before, such as new names:
   * only data at exactly that version differs from what was saved in just that change. "state" for
   * an answer that is the whole of what was saved, such as settings: it replaces data at any older
   * version.
   */
  kind: "change" | "state";
  /** Shows the answer in the data. */
  patch: (data: T) => T;
}

/**
 * Shows what a save answered with in the data of a query at once, when the versions show that the
 * answer is the newest: its predecessor for a change, any older version for a whole state. Data
 * that is newer, such as someone else's change loaded meanwhile, or that misses a change in between,
 * is never written over: it is only loaded again. So is a query without versions (`answer`
 * undefined), as its data may be newer than the answer. Every write of a save's answer to a query
 * goes through here (lint forbids setQueryData elsewhere).
 *
 * A fetch of the query that is under way may have read the data before the call saved it, and
 * would show it as it was once it answers, over the change. So it is cancelled first, and made
 * again: whoever waits for it, such as the loader of a page that is opening, gets the answer of the
 * new fetch. A query that isn't being fetched is loaded again when it is shown (invalidated), as
 * the call may have changed more than its answer says.
 *
 * With `invalidate: false`, the caller invalidates the query itself right after, in the same task
 * (refetchType "active"). That cancels the fetch of a query that is shown and makes it again, so
 * it isn't made again here too, only for the second to be cancelled; a query that isn't shown is
 * left alone by it, and is made again here.
 *
 * Returns what the save made, for the form that saved it to show until the query catches up (see
 * useSavedChanges), and `loaded`, which settles once the query has loaded again: a save is done
 * once what it changed is shown, so its form waits for it. Whoever shows the query shows its
 * errors.
 */
export function showSaved<T>(
  queryClient: QueryClient,
  queryKey: QueryKey,
  answer: SavedAnswer<T> | undefined,
  { invalidate = true }: { invalidate?: boolean } = {},
): { saved: Saved; loaded: Promise<void> } {
  const saved: Saved = { version: answer?.saved, at: Date.now() };
  const query = queryClient.getQueryCache().find<T>({ queryKey, exact: true });
  if (!query) {
    return { saved, loaded: Promise.resolve() };
  }
  const fetching = query.state.fetchStatus !== "idle";
  const restart = fetching && (invalidate || !refetchedByInvalidation(query));
  if (restart) {
    void query.cancel({ silent: true });
  }
  const data = query.state.data;
  if (answer && data !== undefined && isNewest(answer, answer.version(data))) {
    queryClient.setQueryData<T>(queryKey, (current) =>
      current === undefined ? current : answer.patch(current),
    );
  }
  let loaded: Promise<unknown> = Promise.resolve();
  if (restart) {
    loaded = query.fetch();
  } else if (!fetching && invalidate) {
    loaded = queryClient.invalidateQueries({ queryKey, exact: true });
  }
  return {
    saved,
    loaded: loaded.then(
      () => undefined,
      () => undefined,
    ),
  };
}

function isNewest<T>(answer: SavedAnswer<T>, current: number | undefined): boolean {
  if (current === undefined) {
    return false;
  }
  return answer.kind === "change" ? current === answer.saved - 1 : current < answer.saved;
}

/**
 * Whether a query shows what a save made, or something newer: its version is the saved one or
 * newer, or, without versions, it has loaded since the answer of the save. Until then, the form
 * that saved it shows what it saved; from then on, the query's data.
 */
function caughtUp(
  saved: Saved,
  query: { version: number | undefined; dataUpdatedAt: number },
): boolean {
  return saved.version !== undefined && query.version !== undefined
    ? query.version >= saved.version
    : query.dataUpdatedAt >= saved.at;
}

/** What a save made, to show until the query catches up with it. */
interface SavedChange<T> {
  value: T;
  saved: Saved;
}

/**
 * What the saves of a form made, which it shows until the query that shows what was saved has
 * caught up with them (see caughtUp), also when the query couldn't take their answers or fails to
 * load again. `query` is the version of what the query holds, if it has versions, and when it was
 * loaded. Every such state of a form is kept here (caughtUp is this module's own).
 *
 * `record` keeps what a save made. The saves that the query hasn't caught up with are shown in the
 * order that they were made in, by version or, without versions, by when they were answered: an
 * answer that comes late never replaces what a newer save made. `merge` puts a save together with
 * the saves before it that the query hasn't caught up with either: for a save that answers with
 * only what it changed, such as the names of some posts, so that it doesn't hide what an earlier
 * one made. Without it, the newest save is shown, as one that answers with the whole state.
 *
 * `shown` is undefined once the query has caught up with every save: show the query's data then.
 */
export function useSavedChanges<T>(
  query: { version: number | undefined; dataUpdatedAt: number },
  merge: (earlier: T, later: T) => T = (_earlier, later) => later,
): { shown: T | undefined; record: (value: T, saved: Saved) => void } {
  const [saves, setSaves] = useState<readonly SavedChange<T>[]>([]);
  const pending = saves.filter((save) => !caughtUp(save.saved, query));
  const shown = pending.length === 0 ? undefined : pending.map((save) => save.value).reduce(merge);
  return {
    shown,
    record: (value, saved) => {
      setSaves((current) =>
        [...current.filter((save) => !caughtUp(save.saved, query)), { value, saved }].sort((a, b) =>
          order(a.saved, b.saved),
        ),
      );
    },
  };
}

/** The order that two saves were made in: by version, or else by when they were answered. */
function order(a: Saved, b: Saved): number {
  return a.version !== undefined && b.version !== undefined ? a.version - b.version : a.at - b.at;
}

/**
 * Shows a change that the user made at once, before it is saved, such as moving a post in a list.
 * A fetch of the query that is under way may have read the data from before the change, and would
 * show it once it answers, so it is cancelled. The caller loads the query again once its saves are
 * done, which shows what was saved.
 */
export function showUnsavedChange<T>(
  queryClient: QueryClient,
  queryKey: QueryKey,
  change: (data: T) => T,
): void {
  void queryClient.cancelQueries({ queryKey, exact: true });
  queryClient.setQueryData<T>(queryKey, (data) => (data === undefined ? data : change(data)));
}

/**
 * Whether invalidating a query (refetchType "active") cancels its fetch under way and makes it
 * again at once, as QueryClient.refetchQueries does: for a query that a page shows, unless its
 * observers never refetch it (static), and only once it has data. Without data, the fetch under way
 * is joined instead.
 */
function refetchedByInvalidation<T>(query: Query<T>): boolean {
  return query.state.data !== undefined && query.isActive() && !query.isStatic();
}
