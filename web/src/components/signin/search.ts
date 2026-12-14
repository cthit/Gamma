import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import type { QueryClient } from "@tanstack/react-query";
import { useRouterState } from "@tanstack/react-router";
import { loadQueryOptions, type Load } from "@/lib/query";

export function rawSearch(location: { searchStr: string }): URLSearchParams {
  return new URLSearchParams(location.searchStr);
}

export function useSearchParam(name: string): string {
  const searchStr = useRouterState({ select: (state) => state.location.searchStr });
  return rawSearch({ searchStr }).get(name) ?? "";
}

export function useSearchFlags<const Flag extends string>(known: readonly Flag[]): Flag[] {
  const searchStr = useRouterState({ select: (state) => state.location.searchStr });
  const search = rawSearch({ searchStr });
  return known.filter((flag) => search.has(flag));
}

export function loadStep<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  return queryClient.query({
    ...loadQueryOptions(load, method, input),
    staleTime: 0,
    gcTime: 0,
  });
}
