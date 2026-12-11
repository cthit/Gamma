import type { DescMessage, DescMethodUnary, MessageInitShape } from "@bufbuild/protobuf";
import { createConnectQueryKey, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient, type QueryClient } from "@tanstack/react-query";
import { redirect, useNavigate } from "@tanstack/react-router";
import { useEffect } from "react";
import { loadQueryOptions, type Load } from "@/lib/query";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { samePath } from "@/lib/rpc";
import { useSecretMutation } from "@/lib/secret-mutation";

/**
 * How long a secret is kept once nothing shows it. Long enough for the page whose loader loaded
 * it to show it, but no longer: a secret must not stay behind for another page or user to find.
 */
const SECRET_GC_TIME = 5_000;

/** What marks the query of a step that shows a secret, to forget it (see forgetSecrets). */
const secretMeta = { secret: true } as const;

/**
 * Loads a step of the sign-in pages fresh from Gamma. They show what is pending in the session,
 * which changes with every step, so a cached answer could show a step that is over.
 */
export async function loadFresh<I extends DescMessage, O extends DescMessage>(
  queryClient: QueryClient,
  load: Load,
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  return queryClient.query({ ...loadQueryOptions(load, method, input), staleTime: 0 });
}

/**
 * Loads a page whose request or answer holds a secret, such as the key of an authenticator app, a
 * new recovery key or what a mailed link is for, fresh from Gamma like loadFresh, for the page to
 * show with useSecretStep. The loader only reads the answer, such as where to go instead, and
 * returns none of it, which the router would keep (see lib/secret-route.ts). Lint holds every such
 * method to these (see eslint.config.js), and the route that loads it to secretRoute.
 */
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

/**
 * Shows the secret of a step, and forgets it once the page is left, however it is left: with a
 * link, the back button or a change. A step left for another document is gone with the app, which
 * is loaded again should the browser show the document from its back-forward cache (see
 * lib/document-left.ts), so that Gamma decides once more what it shows.
 */
export function useSecretStep<I extends DescMessage, O extends DescMessage>(
  method: DescMethodUnary<I, O>,
  input: MessageInitShape<I>,
) {
  const queryClient = useQueryClient();
  useEffect(
    () => () => {
      // Once this page has stopped showing it. A page that shows it again keeps it.
      queueMicrotask(() => {
        forgetSecrets(queryClient);
      });
    },
    [queryClient],
  );
  return useSuspenseQuery(method, input, { gcTime: SECRET_GC_TIME, meta: secretMeta }).data;
}

/** Where Gamma sends the user, made safe to follow. */
function safe(location: string): string {
  return samePath(location) ?? "/";
}

/** Sends a page elsewhere when Gamma says it can't be shown, such as a step that is over. */
export function redirectIfMoved(response: { location: string }) {
  if (response.location) {
    throw redirect({ href: safe(response.location), replace: true });
  }
}

/**
 * Forgets the secrets of the steps that no page shows or loads: every query loaded by
 * loadSecretStep or useSecretStep. Removing a query that is being fetched would cancel the loader
 * of the page navigated to.
 */
export function forgetSecrets(queryClient: QueryClient) {
  queryClient.removeQueries({
    predicate: (query) =>
      query.meta?.["secret"] === true &&
      query.getObserversCount() === 0 &&
      query.state.fetchStatus === "idle",
  });
}

/**
 * A change to how the user signs in. Gamma answers with the page to go to next, or with a Redirect
 * to the sign-in page when the change ended the session. Many of them send a secret, such as a new
 * password or a code, so none of them is kept (see lib/secret-mutation.ts).
 */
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
        // The next page loads what it shows fresh, unless the user has gone elsewhere meanwhile.
        await leadTo(() => navigate({ href: safe(location) }));
      } else {
        await queryClient.invalidateQueries({ queryKey, type: "active" });
      }
      // Steps that are over can hold secrets, such as a recovery key. Forget them.
      forgetSecrets(queryClient);
    },
    // Field errors are for the form to show while it is on the page; anything else, or anything
    // once the user has left, is told in a message (see failures.ts).
    meta: fieldFailuresShownInPlace,
  });
}
