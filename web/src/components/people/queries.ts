import { createConnectQueryKey } from "@connectrpc/connect-query";
import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import type { QueryClient } from "@tanstack/react-query";
import { PeopleService, PostService } from "@/gen/gamma/web/v1/people_pb";
import { SearchService } from "@/gen/gamma/web/v1/search_pb";

/**
 * Fetches everything about people and posts again after a change: the pages, and the search
 * index. Pages that aren't shown are fetched too, so the page a change leads to opens up to date.
 */
export function refreshPeople(queryClient: QueryClient) {
  return Promise.all(
    [PeopleService, PostService, SearchService].map((schema) =>
      queryClient.invalidateQueries({
        queryKey: createConnectQueryKey({ schema, cardinality: undefined }),
        refetchType: "all",
      }),
    ),
  );
}

/** Matches the queries of a method, of any input or only of `input`. */
export function queryKey<I extends DescMessage, O extends DescMessage>(
  schema: DescMethodUnary<I, O>,
  input?: MessageInitShape<I>,
) {
  return createConnectQueryKey({ schema, input, cardinality: undefined });
}
