import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import type { QueryClient } from "@tanstack/react-query";
import { useRouterState } from "@tanstack/react-router";
import { loadQueryOptions, type Load } from "@/lib/query";

/**
 * The query parameters of the url as they were written. Tokens and flags are read from here: the
 * router parses values that look like JSON, and would write parsed flags back into the url.
 */
export function rawSearch(location: { searchStr: string }): URLSearchParams {
  return new URLSearchParams(location.searchStr);
}

/**
 * A query parameter of the url of the page shown, as it was written, such as the token of a link
 * that was mailed. A page reads a secret of its url with this, never from what its loader returned,
 * which the router keeps (see lib/secret-route.ts).
 */
export function useSearchParam(name: string): string {
  const searchStr = useRouterState({ select: (state) => state.location.searchStr });
  return rawSearch({ searchStr }).get(name) ?? "";
}

/** The flags of the url that Gamma redirects to a page with, such as ?error. */
export function useSearchFlags<const Flag extends string>(known: readonly Flag[]): Flag[] {
  const searchStr = useRouterState({ select: (state) => state.location.searchStr });
  const search = rawSearch({ searchStr });
  return known.filter((flag) => search.has(flag));
}

/**
 * Loads what a sign-in page shows, never from the cache, since it depends on the session's step.
 * It keeps nothing, so a page that shows what it loaded gets it from its loader: never for a
 * method that holds a secret, which a page loads with loadSecretStep (see
 * components/security/data.ts).
 */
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
