import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import { createQueryOptions } from "@connectrpc/connect-query";
import type { Query, QueryClient, QueryKey } from "@tanstack/react-query";
import { useState } from "react";
import { callFor, transport, type Load } from "@/lib/rpc";

export type { Load } from "@/lib/rpc";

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

export function ensureQuery<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  return queryClient.query({ ...loadQueryOptions(load, method, input), staleTime: "static" });
}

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

export async function prefetchQuery<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
): Promise<void> {
  try {
    await queryClient.query(loadQueryOptions(load, method, input));
  } catch {
    return;
  }
}

export interface Saved {
  version: number | undefined;
  at: number;
}

export interface SavedAnswer<T> {
  version: (data: T) => number | undefined;
  saved: number;
  kind: "change" | "state";
  patch: (data: T) => T;
}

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

function caughtUp(
  saved: Saved,
  query: { version: number | undefined; dataUpdatedAt: number },
): boolean {
  return saved.version !== undefined && query.version !== undefined
    ? query.version >= saved.version
    : query.dataUpdatedAt >= saved.at;
}

interface SavedChange<T> {
  value: T;
  saved: Saved;
}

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

function order(a: Saved, b: Saved): number {
  return a.version !== undefined && b.version !== undefined ? a.version - b.version : a.at - b.at;
}

export function showUnsavedChange<T>(
  queryClient: QueryClient,
  queryKey: QueryKey,
  change: (data: T) => T,
): void {
  void queryClient.cancelQueries({ queryKey, exact: true });
  queryClient.setQueryData<T>(queryKey, (data) => (data === undefined ? data : change(data)));
}

function refetchedByInvalidation<T>(query: Query<T>): boolean {
  return query.state.data !== undefined && query.isActive() && !query.isStatic();
}
