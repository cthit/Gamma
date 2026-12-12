import { createConnectQueryKey } from "@connectrpc/connect-query";
import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import type { QueryClient } from "@tanstack/react-query";
import { PeopleService, PostService } from "@/gen/gamma/web/v1/people_pb";
import { SearchService } from "@/gen/gamma/web/v1/search_pb";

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

export function queryKey<I extends DescMessage, O extends DescMessage>(
  schema: DescMethodUnary<I, O>,
  input?: MessageInitShape<I>,
) {
  return createConnectQueryKey({ schema, input, cardinality: undefined });
}
