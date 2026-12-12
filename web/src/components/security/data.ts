import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import { createConnectQueryKey, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient, type QueryClient } from "@tanstack/react-query";
import { redirect, useNavigate } from "@tanstack/react-router";
import { useEffect } from "react";
import { loadQueryOptions, type Load } from "@/lib/query";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { samePath } from "@/lib/rpc";
import { useSecretMutation } from "@/lib/secret-mutation";

const SECRET_GC_TIME = 5_000;

const secretMeta = { secret: true } as const;

export async function loadFresh<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  return queryClient.query({ ...loadQueryOptions(load, method, input), staleTime: 0 });
}

export async function loadSecretStep<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  return queryClient.query({
    ...loadQueryOptions(load, method, input),
    staleTime: 0,
    gcTime: SECRET_GC_TIME,
    meta: secretMeta,
  });
}

export function useSecretStep<I extends DescMessage, O extends DescMessage>(
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  const queryClient = useQueryClient();
  useEffect(
    () => () => {
      queueMicrotask(() => {
        forgetSecrets(queryClient);
      });
    },
    [queryClient],
  );
  return useSuspenseQuery(method, input, { gcTime: SECRET_GC_TIME, meta: secretMeta }).data;
}

function safe(location: string): string {
  return samePath(location) ?? "/";
}

export function redirectIfMoved(response: { location: string }) {
  if (response.location) {
    throw redirect({ href: safe(response.location), replace: true });
  }
}

export function forgetSecrets(queryClient: QueryClient) {
  queryClient.removeQueries({
    predicate: (query) =>
      query.meta?.["secret"] === true &&
      query.getObserversCount() === 0 &&
      query.state.fetchStatus === "idle",
  });
}

export function useChange<I extends DescMessage, O extends DescMessage>(
  method: DescMethodUnary<I, O>,
) {
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  return useSecretMutation(method, {
    onSuccess: async (response, { leadTo }) => {
      const queryKey = createConnectQueryKey({ schema: method.parent, cardinality: undefined });
      const location = "location" in response ? response.location : undefined;
      if (typeof location === "string" && location) {
        await leadTo(() => navigate({ href: safe(location) }));
      } else {
        await queryClient.invalidateQueries({ queryKey, type: "active" });
      }
      forgetSecrets(queryClient);
    },
    meta: fieldFailuresShownInPlace,
  });
}
