import { createFileRoute } from "@tanstack/react-router";
import { ConsentPage, ConsentIssuePage } from "@/components/signin/consent";
import { loadStep, rawSearch } from "@/components/signin/search";
import { ConsentService } from "@/gen/gamma/web/v1/signin_pb";

/**
 * Authorizing a client to use your account. Gamma's authorization endpoint sends the browser here,
 * and the decision is posted back to it.
 */
export const Route = createFileRoute("/_standalone/oauth2/consent")({
  loader: async ({ context, ...load }) => {
    const search = rawSearch(load.location);
    const request = {
      clientId: search.get("client_id") ?? undefined,
      scope: search.get("scope") ?? undefined,
      state: search.get("state") ?? undefined,
    };
    const response = await loadStep(
      context.queryClient,
      load,
      ConsentService.method.getConsent,
      request,
    );
    return { request, result: response.result };
  },
  component: Consent,
});

function Consent() {
  const { request, result } = Route.useLoaderData();
  if (result.case === "consent") {
    return (
      <ConsentPage
        consent={result.value}
        clientId={request.clientId ?? ""}
        state={request.state ?? ""}
      />
    );
  }
  return (
    <ConsentIssuePage
      title={result.value?.title ?? "Client can't be authorized"}
      description={result.value?.description ?? ""}
    />
  );
}
