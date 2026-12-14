import type {
  DescMessage,
  DescMethodUnary,
  MessageInitShape,
  MessageShape,
} from "@bufbuild/protobuf";
import type { ConnectError, ContextValues } from "@connectrpc/connect";
import { useTransport } from "@connectrpc/connect-query";
import { useMutation } from "@tanstack/react-query";
import { useActionStart, type ActionContext } from "@/lib/busy";
import { departureSignal, hasDeparted } from "@/lib/document-left";
import type { FailureMeta } from "@/lib/failures";
import { departedFailure } from "@/lib/rpc";

type Ticket = Readonly<Record<string, never>>;

const requests = new WeakMap<
  Ticket,
  { input: unknown; contextValues: ContextValues | undefined }
>();
const answers = new WeakMap<Ticket, unknown>();

export function useSecretMutation<I extends DescMessage, O extends DescMessage>(
  method: DescMethodUnary<I, O>,
  {
    meta,
    onSuccess,
  }: {
    meta?: FailureMeta;
    onSuccess?: (response: MessageShape<O>, context: ActionContext) => unknown;
  } = {},
) {
  const transport = useTransport();
  const start = useActionStart();
  const mutation = useMutation<undefined, ConnectError, Ticket>({
    mutationFn: async (ticket) => {
      const request = requests.get(ticket);
      requests.delete(ticket);
      if (request === undefined) {
        throw new Error("The request of this call was sent already.");
      }
      let response: { message: MessageShape<O> };
      try {
        response = await transport.unary(
          method,
          departureSignal,
          undefined,
          undefined,
          request.input as MessageInitShape<I>,
          request.contextValues,
        );
      } catch (error) {
        throw hasDeparted() ? departedFailure() : error;
      }
      if (hasDeparted()) {
        throw departedFailure();
      }
      answers.set(ticket, response.message);
      return undefined;
    },
    gcTime: 0,
    ...(meta ? { meta } : {}),
  });

  async function mutateKept(
    input: MessageInitShape<I>,
    contextValues: ContextValues | undefined,
  ): Promise<MessageShape<O>> {
    const context = start();
    const ticket: Ticket = Object.freeze({});
    requests.set(ticket, { input, contextValues });
    let response: MessageShape<O>;
    try {
      await mutation.mutateAsync(ticket);
      response = answers.get(ticket) as MessageShape<O>;
    } finally {
      requests.delete(ticket);
      answers.delete(ticket);
    }
    if (hasDeparted()) {
      throw departedFailure();
    }
    await onSuccess?.(response, context);
    if (hasDeparted()) {
      throw departedFailure();
    }
    return response;
  }

  return {
    mutateAsync: (input: MessageInitShape<I>) => mutateKept(input, undefined),
    mutateKept,
    error: mutation.error,
    isIdle: mutation.isIdle,
    reset: mutation.reset,
  };
}
