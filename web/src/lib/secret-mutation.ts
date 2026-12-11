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

/*
 * Secrets, such as passwords, codes, reset and registration tokens, recovery keys and new client
 * secrets or api key tokens, are never kept in the page's state: not after the call that sends or
 * gets them. TanStack Query keeps the request of a mutation (its `variables`) and its answer
 * (`data`) in the mutation cache, also once it failed, for minutes after its form is gone. So a
 * call whose request or answer holds a secret goes through useSecretMutation, which hands neither
 * to TanStack Query. Gamma marks the fields that hold secrets with `debug_redact` in /proto, and
 * lint holds every such method to this (see eslint.config.js).
 *
 * Nor are they kept once the document is left (see lib/document-left.ts): its call is aborted
 * then, and an answer that arrived all the same is dropped, before anything is done with it.
 */

/**
 * What the mutation of a call that holds a secret is given in place of its request: nothing but a
 * key to it, which the call takes the request by once.
 */
type Ticket = Readonly<Record<string, never>>;

/** The requests that a call is about to send, and the context to send them in, by its ticket. */
const requests = new WeakMap<
  Ticket,
  { input: unknown; contextValues: ContextValues | undefined }
>();
/** The answers that a call got, until the caller takes them, by its ticket. */
const answers = new WeakMap<Ticket, unknown>();

/**
 * A mutation of a method whose request or answer holds a secret, such as a password (see above).
 * Its failure is told like any other (see lib/failures.ts): `error` is that of its last call, for
 * the form to show, and `meta` says whether the form shows it.
 *
 * `mutateAsync` sends the request and resolves with the answer, after `onSuccess` has done with it,
 * such as going to the next step. `onSuccess` is told what an action that started with the call is
 * (see ActionContext): it leads the user elsewhere only with its `leadTo`, so never once they have
 * started to go elsewhere themselves. TanStack Query only gets a key that the call takes the request by,
 * and no answer, and forgets the mutation as soon as no component shows it (gcTime 0).
 */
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
    // Nothing is done with an answer once the document is left, and nobody gets it.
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
    /** Like mutateAsync, for a call that keeps the user on the page (see useKeepOnPage). */
    mutateKept,
    /** The failure of the last call, if it failed. */
    error: mutation.error,
    /** Whether no call has been made, or the last one was reset. */
    isIdle: mutation.isIdle,
    /** Forgets the last call's failure. */
    reset: mutation.reset,
  };
}
