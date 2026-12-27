import { Code } from "@connectrpc/connect";
import { createConnectQueryKey, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { ApiKeyDetailsCard } from "@/components/clients/api-key-details";
import { ApiKeyScopesCard } from "@/components/clients/api-key-scopes";
import {
  DirectorySettingsCard,
  ProvisionSettingsCard,
} from "@/components/clients/api-key-settings";
import { ApiKeyCredentialsCard } from "@/components/clients/credentials";
import { NotFound } from "@/components/clients/not-found";
import { useKeepOnPage, useOneTimeCredentials } from "@/components/clients/one-time-credentials";
import { forgetApiKeyList } from "@/components/clients/queries";
import { Page } from "@/components/page";
import { ConfirmButton } from "@/components/confirm-button";
import { ApiKeysService, type ApiKeyCredentials } from "@/gen/gamma/web/v1/clients_pb";
import { hasCode } from "@/lib/rpc";
import { useMe } from "@/lib/session";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { useSecretMutation } from "@/lib/secret-mutation";
import { RouteError } from "@/components/route-error";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/api-keys/$id")({
  loader: ({ context, params, ...load }) =>
    ensureQuery(context.queryClient, load, ApiKeysService.method.getApiKey, { id: params.id }),
  component: ApiKey,
  errorComponent: ({ error }) =>
    hasCode(error, Code.NotFound) ? <ApiKeyNotFound /> : <RouteError error={error} />,
});

function ApiKey() {
  const { id } = Route.useParams();
  return <ApiKeyPage key={id} id={id} />;
}

function ApiKeyPage({ id }: { id: string }) {
  const { apiKey, directorySettings, provisionSettings, superGroupTypes, scopeOptions } =
    useSuspenseQuery(ApiKeysService.method.getApiKey, { id }).data;
  const { admin } = useMe();
  const [credentials, setCredentials] = useOneTimeCredentials<ApiKeyCredentials>(id);
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const reset = useSecretMutation(ApiKeysService.method.resetApiKeyToken);
  const remove = useMutation(ApiKeysService.method.deleteApiKey);
  const { keep, deliver } = useKeepOnPage();

  if (!apiKey) {
    return null;
  }

  async function resetToken({ shown }: ActionContext) {
    const { credentials } = await keep(reset, { id });
    if (credentials) {
      deliver(shown(), setCredentials, {
        key: id,
        path: `/api-keys/${id}`,
        value: credentials,
        what: "api key token",
      });
    }
  }

  async function deleteKey({ leadTo }: ActionContext) {
    await remove.mutateAsync({ id });
    forgetApiKeyList(queryClient);
    await leadTo(() => navigate({ to: "/api-keys" }));
    queryClient.removeQueries({
      queryKey: createConnectQueryKey({
        schema: ApiKeysService.method.getApiKey,
        input: { id },
        cardinality: undefined,
      }),
    });
  }

  return (
    <Page
      title={apiKey.prettyName}
      back={admin ? { to: "/api-keys", label: "Api keys" } : undefined}
      width="narrow"
    >
      {credentials ? (
        <ApiKeyCredentialsCard key={credentials.token} credentials={credentials} />
      ) : null}
      <BusyScope>
        <ApiKeyDetailsCard
          apiKey={apiKey}
          showName={false}
          actions={
            <>
              <ConfirmButton
                title={<>Reset the token for {apiKey.prettyName}?</>}
                description="The current token stops working immediately. Copy the replacement before leaving this page and update any application that uses it."
                confirm="Generate new token"
                action={resetToken}
              >
                Reset token
              </ConfirmButton>
              {admin ? (
                <ConfirmButton
                  title={<>Delete API key {apiKey.prettyName}?</>}
                  description="Requests using this key will stop working. This cannot be undone."
                  confirm="Delete API key"
                  action={deleteKey}
                >
                  Delete
                </ConfirmButton>
              ) : null}
            </>
          }
        />
      </BusyScope>
      <ApiKeyScopesCard
        apiKey={apiKey}
        scopeOptions={scopeOptions}
        editable={admin && apiKey.canEditScopes}
      />
      {directorySettings ? (
        <DirectorySettingsCard apiKeyId={id} settings={directorySettings} types={superGroupTypes} />
      ) : null}
      {provisionSettings ? (
        <ProvisionSettingsCard apiKeyId={id} settings={provisionSettings} types={superGroupTypes} />
      ) : null}
    </Page>
  );
}

function ApiKeyNotFound() {
  const { id } = Route.useParams();
  return (
    <NotFound thing="Api key" id={id} list={{ to: "/api-keys", label: "Go to all api keys" }} />
  );
}
