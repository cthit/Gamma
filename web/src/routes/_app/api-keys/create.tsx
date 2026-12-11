import { useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute, useNavigate, useRouter } from "@tanstack/react-router";
import { openWithCredentials, useKeepOnPage } from "@/components/clients/one-time-credentials";
import { useSecretMutation } from "@/lib/secret-mutation";
import { forgetApiKeyList, requireAdminPage } from "@/components/clients/queries";
import { FormFields } from "@/components/form-actions";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { ApiKeysService } from "@/gen/gamma/web/v1/clients_pb";
import { Field } from "@/lib/forms";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { formValues } from "@/lib/form-submit";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/api-keys/create")({
  loader: async ({ context, ...load }) => {
    await requireAdminPage(context.queryClient, load);
    await ensureQuery(context.queryClient, load, ApiKeysService.method.listApiKeyTypes, {});
  },
  component: CreateApiKey,
});

const fieldNames = ["prettyName", "svDescription", "enDescription", "keyType"] as const;
type FieldName = (typeof fieldNames)[number];

function CreateApiKey() {
  const { keyTypes } = useSuspenseQuery(ApiKeysService.method.listApiKeyTypes, {}).data;
  const navigate = useNavigate();
  const router = useRouter();
  const queryClient = useQueryClient();
  // The answer holds the token, which is shown once (see lib/secret-mutation.ts).
  const create = useSecretMutation(ApiKeysService.method.createApiKey, {
    meta: fieldFailuresShownInPlace,
  });
  // The user stays on the page until the key is created, and its page shows the token.
  const { keep } = useKeepOnPage();
  const errors = fieldErrors<FieldName>(create.error);

  /**
   * Creates the api key and opens its page, which shows its token once. The user can't leave
   * meanwhile, as it is never shown again.
   */
  async function submit(form: HTMLFormElement) {
    const { credentials } = await keep(create, formValues(form, fieldNames));
    if (!credentials) return;
    forgetApiKeyList(queryClient);
    await openWithCredentials(
      router,
      {
        key: credentials.apiKeyId,
        path: `/api-keys/${credentials.apiKeyId}`,
        value: credentials,
        what: "api key token",
      },
      () => navigate({ to: "/api-keys/$id", params: { id: credentials.apiKeyId } }),
    );
  }

  return (
    <Page title="Create api key" back={{ to: "/api-keys", label: "Api keys" }} width="narrow">
      <RpcForm noValidate onSave={submit}>
        <Card>
          <CardContent>
            <div>
              <FormFields>
                <Field label="Pretty name" error={errors.prettyName}>
                  {(control) => <Input {...control} name="prettyName" type="text" />}
                </Field>
                <FormFields columns={2}>
                  <Field label="Swedish description" error={errors.svDescription}>
                    {(control) => <Input {...control} name="svDescription" type="text" />}
                  </Field>
                  <Field label="English description" error={errors.enDescription}>
                    {(control) => <Input {...control} name="enDescription" type="text" />}
                  </Field>
                </FormFields>
                <Field label="Key type" error={errors.keyType}>
                  {(control) => (
                    <NativeSelect
                      {...control}
                      name="keyType"
                      defaultValue={keyTypes[0]}
                      className="font-mono"
                    >
                      {keyTypes.map((type) => (
                        <NativeSelectOption key={type} value={type}>
                          {type}
                        </NativeSelectOption>
                      ))}
                    </NativeSelect>
                  )}
                </Field>
              </FormFields>
            </div>
          </CardContent>
          <CardFooter>
            <Button type="submit">Create api key</Button>
          </CardFooter>
        </Card>
      </RpcForm>
    </Page>
  );
}
