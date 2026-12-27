import { useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute, useNavigate, useRouter } from "@tanstack/react-router";
import { ShieldAlert } from "lucide-react";
import { useState } from "react";
import { ScopeBadges, ScopePicker } from "@/components/clients/api-key-scopes";
import { openWithCredentials, useKeepOnPage } from "@/components/clients/one-time-credentials";
import { useSecretMutation } from "@/lib/secret-mutation";
import { forgetApiKeyList, requireAdminPage } from "@/components/clients/queries";
import { FormFields } from "@/components/form-actions";
import { Page } from "@/components/page";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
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
    await ensureQuery(context.queryClient, load, ApiKeysService.method.getApiKeyFormOptions, {});
  },
  component: CreateApiKey,
});

const fieldNames = ["prettyName", "svDescription", "enDescription"] as const;
type FieldName = (typeof fieldNames)[number] | "scopes";

const CUSTOM_BUNDLE = "custom";

function CreateApiKey() {
  const { scopes: scopeOptions, bundles } = useSuspenseQuery(
    ApiKeysService.method.getApiKeyFormOptions,
    {},
  ).data;
  const [selectedBundle, setSelectedBundle] = useState<string>(bundles[0]?.id ?? CUSTOM_BUNDLE);
  const [customScopes, setCustomScopes] = useState<string[]>([]);
  const navigate = useNavigate();
  const router = useRouter();
  const queryClient = useQueryClient();
  const create = useSecretMutation(ApiKeysService.method.createApiKey, {
    meta: fieldFailuresShownInPlace,
  });
  const { keep } = useKeepOnPage();
  const errors = fieldErrors<FieldName>(create.error);

  const activeBundle = bundles.find((bundle) => bundle.id === selectedBundle);
  const chosenScopes = activeBundle ? activeBundle.scopes : customScopes;
  const restrictTypes = activeBundle ? activeBundle.defaultRestrictSuperGroupTypes : true;

  async function submit(form: HTMLFormElement) {
    const base = formValues(form, fieldNames);
    const { credentials } = await keep(create, {
      ...base,
      scopes: chosenScopes,
      restrictSuperGroupTypes: restrictTypes,
    });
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
                <div className="flex flex-col gap-2">
                  <span className="text-sm font-medium">Permissions</span>
                  <div className="flex flex-col gap-2">
                    {bundles.map((bundle) => {
                      const inputId = `bundle-${bundle.id}`;
                      return (
                        <div
                          key={bundle.id}
                          className="flex items-start gap-3 rounded-md border bg-muted/40 p-3"
                        >
                          <input
                            id={inputId}
                            type="radio"
                            name="bundle"
                            className="mt-0.5 size-4 shrink-0 cursor-pointer accent-primary"
                            checked={selectedBundle === bundle.id}
                            onChange={() => {
                              setSelectedBundle(bundle.id);
                            }}
                          />
                          <div className="flex min-w-0 flex-1 flex-col gap-1.5">
                            <div className="flex flex-wrap items-center gap-2">
                              <label
                                htmlFor={inputId}
                                className="cursor-pointer text-sm font-medium"
                              >
                                {bundle.label}
                              </label>
                              {bundle.sensitive ? (
                                <Badge variant="warning">
                                  <ShieldAlert aria-hidden />
                                  Sensitive
                                </Badge>
                              ) : null}
                            </div>
                            <p className="text-xs text-muted-foreground">{bundle.description}</p>
                            <ScopeBadges scopes={bundle.scopes} scopeOptions={scopeOptions} />
                          </div>
                        </div>
                      );
                    })}
                    <div className="flex items-start gap-3 rounded-md border bg-muted/40 p-3">
                      <input
                        id="bundle-custom"
                        type="radio"
                        name="bundle"
                        className="mt-0.5 size-4 shrink-0 cursor-pointer accent-primary"
                        checked={selectedBundle === CUSTOM_BUNDLE}
                        onChange={() => {
                          setSelectedBundle(CUSTOM_BUNDLE);
                        }}
                      />
                      <div className="flex min-w-0 flex-1 flex-col gap-1">
                        <label
                          htmlFor="bundle-custom"
                          className="cursor-pointer text-sm font-medium"
                        >
                          Custom scopes
                        </label>
                        <p className="text-xs text-muted-foreground">
                          Select individual scopes to grant only what this application needs.
                        </p>
                      </div>
                    </div>
                  </div>
                  {selectedBundle === CUSTOM_BUNDLE ? (
                    <div className="pt-2">
                      <ScopePicker
                        options={scopeOptions}
                        selected={customScopes}
                        onChange={setCustomScopes}
                      />
                    </div>
                  ) : null}
                  {errors.scopes ? (
                    <p className="text-xs text-destructive-text">{errors.scopes}</p>
                  ) : null}
                </div>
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
