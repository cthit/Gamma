import { useQueryClient } from "@tanstack/react-query";
import { useNavigate, useRouter } from "@tanstack/react-router";
import { Plus } from "lucide-react";
import { useRef, useState, type ReactNode } from "react";
import { FormFields } from "@/components/form-actions";
import { Page } from "@/components/page";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { ClientsService, type ClientSuperGroup } from "@/gen/gamma/web/v1/clients_pb";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { Field, FieldError } from "@/lib/forms";
import { formValues } from "@/lib/form-submit";
import { fieldErrors, type FieldErrors } from "@/lib/rpc";
import type { ActionContext } from "@/lib/busy";
import { RpcForm } from "@/lib/rpc-form";
import { openWithCredentials, useKeepOnPage } from "./one-time-credentials";
import { useSecretMutation } from "@/lib/secret-mutation";
import { forgetClientLists } from "./queries";

interface Restriction {
  key: number;
  superGroupId: string;
}

const textFields = ["prettyName", "svDescription", "enDescription", "redirectUrl"] as const;
type TextFieldName = (typeof textFields)[number];
type FieldName = TextFieldName | "restrictions";

/**
 * Creates an official client (admins) or a client of your own. Both open the new client's page,
 * which shows its credentials once.
 */
export function CreateClientForm({
  title,
  intro,
  superGroups,
}: {
  title: string;
  intro?: ReactNode;
  /** The super groups an official client can be restricted to. Unset for your own clients. */
  superGroups?: ClientSuperGroup[];
}) {
  const navigate = useNavigate();
  const router = useRouter();
  const queryClient = useQueryClient();
  const [restrictions, setRestrictions] = useState<Restriction[]>([]);
  // Keys for restriction rows, so that removing one keeps the others' state.
  const nextKeyRef = useRef(0);

  // The answer holds the client secret, which is shown once (see lib/secret-mutation.ts).
  const createOfficial = useSecretMutation(ClientsService.method.createOfficialClient, {
    meta: fieldFailuresShownInPlace,
  });
  const createMine = useSecretMutation(ClientsService.method.createMyClient, {
    meta: fieldFailuresShownInPlace,
  });
  // The user stays on the page until the client is created, and its page shows the secret.
  const { keep } = useKeepOnPage();
  const errors = fieldErrors<FieldName>(superGroups ? createOfficial.error : createMine.error);

  /**
   * Creates the client and opens its page, which shows its credentials once. The user can't leave
   * meanwhile, as they are never shown again.
   */
  async function submit(form: HTMLFormElement, { leadTo }: ActionContext) {
    const values = formValues(form, [...textFields, "generateApiKey", "emailScope"]);
    const client = {
      prettyName: values.prettyName,
      svDescription: values.svDescription,
      enDescription: values.enDescription,
      redirectUrl: values.redirectUrl,
      generateApiKey: values.generateApiKey === "on",
      emailScope: values.emailScope === "on",
    };
    const created = superGroups
      ? await keep(createOfficial, {
          ...client,
          restrictions: restrictions.map((restriction) => restriction.superGroupId),
        })
      : await keep(createMine, client);
    forgetClientLists(queryClient);
    if (created.credentials) {
      await openWithCredentials(
        router,
        {
          key: created.id,
          path: `/clients/${created.id}`,
          value: created.credentials,
          what: "client secret",
        },
        () => navigate({ to: "/clients/$id", params: { id: created.id } }),
      );
    } else {
      await leadTo(() => navigate({ to: "/clients/$id", params: { id: created.id } }));
    }
  }

  function addRestriction() {
    const key = nextKeyRef.current++;
    setRestrictions([...restrictions, { key, superGroupId: superGroups?.[0]?.id ?? "" }]);
  }

  return (
    <Page
      title={title}
      description={intro}
      back={
        superGroups
          ? { to: "/clients", label: "Official clients" }
          : { to: "/my-clients", label: "Your clients" }
      }
      width="narrow"
    >
      <RpcForm noValidate onSave={submit}>
        <Card>
          <CardContent>
            <div className="flex flex-col gap-6">
              <FormFields>
                <TextField name="prettyName" label="Pretty name" errors={errors} />
                <FormFields columns={2}>
                  <TextField name="svDescription" label="Swedish description" errors={errors} />
                  <TextField name="enDescription" label="English description" errors={errors} />
                </FormFields>
                <TextField name="redirectUrl" label="Redirect url" mono errors={errors} />
              </FormFields>
              <div className="flex flex-col gap-3 border-t pt-5">
                <Choice name="generateApiKey" label="Generate api key" />
                <Choice name="emailScope" label="Include email scope" />
              </div>
              {superGroups ? (
                <div className="flex flex-col gap-3 border-t pt-5">
                  <h3 className="text-sm font-medium">Super group restrictions</h3>
                  {restrictions.map((restriction) => (
                    <div key={restriction.key} className="flex items-center gap-2">
                      <NativeSelect
                        aria-label="Super group restriction"
                        value={restriction.superGroupId}
                        onChange={(event) => {
                          const superGroupId = event.currentTarget.value;
                          setRestrictions(
                            restrictions.map((other) =>
                              other.key === restriction.key ? { ...other, superGroupId } : other,
                            ),
                          );
                        }}
                      >
                        {superGroups.map((superGroup) => (
                          <NativeSelectOption key={superGroup.id} value={superGroup.id}>
                            {superGroup.prettyName}
                          </NativeSelectOption>
                        ))}
                      </NativeSelect>
                      <Button
                        variant="secondary"
                        aria-label="Delete restriction"
                        onClick={() => {
                          setRestrictions(
                            restrictions.filter((other) => other.key !== restriction.key),
                          );
                        }}
                      >
                        Delete
                      </Button>
                    </div>
                  ))}
                  <div>
                    <Button variant="secondary" onClick={addRestriction}>
                      <Plus aria-hidden />
                      Add restriction
                    </Button>
                  </div>
                  {errors.restrictions ? <FieldError>{errors.restrictions}</FieldError> : null}
                </div>
              ) : null}
            </div>
          </CardContent>
          <CardFooter>
            <Button type="submit">Create</Button>
          </CardFooter>
        </Card>
      </RpcForm>
    </Page>
  );
}

function TextField({
  name,
  label,
  errors,
  mono = false,
}: {
  name: TextFieldName;
  label: string;
  errors: FieldErrors<FieldName>;
  mono?: boolean;
}) {
  return (
    <Field label={label} error={errors[name]}>
      {(control) => (
        <Input {...control} name={name} type="text" className={mono ? "font-mono" : undefined} />
      )}
    </Field>
  );
}

function Choice({ name, label }: { name: string; label: string }) {
  return (
    <label className="flex min-h-6 w-fit cursor-pointer items-center gap-3 text-sm font-medium">
      <input type="checkbox" name={name} className="size-4 accent-primary" />
      {label}
    </label>
  );
}
