import { createConnectQueryKey } from "@connectrpc/connect-query";
import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";

export function queryKey<I extends DescMessage, O extends DescMessage>(
  schema: DescMethodUnary<I, O>,
  input?: MessageInitShape<I>,
) {
  return createConnectQueryKey({ schema, input, cardinality: undefined });
}
