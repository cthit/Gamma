import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { UnauthorizedPage } from "@/components/error-pages";
import { refreshPeople } from "@/components/people/queries";
import { AcceptanceYearField, LanguageField } from "@/components/people/user-fields";
import { EmailInput } from "@/components/private-email";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { FormFields } from "@/components/form-actions";
import { Page } from "@/components/page";
import { Input } from "@/components/ui/input";
import { PeopleService } from "@/gen/gamma/web/v1/people_pb";
import { Field, FieldError } from "@/lib/forms";
import { everyFailureShownInPlace } from "@/lib/failures";
import { formValues } from "@/lib/form-submit";
import { errorMessage, fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useSession } from "@/lib/session";
import { useSecretMutation } from "@/lib/secret-mutation";
import type { ActionContext } from "@/lib/busy";

export const Route = createFileRoute("/_app/users/create")({
  component: CreateUser,
});

function CreateUser() {
  const { user } = useSession();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const [thisYear] = useState(() => new Date().getFullYear());

  const create = useSecretMutation(PeopleService.method.createUser, {
    meta: everyFailureShownInPlace,
  });
  const errors = fieldErrors<
    "firstName" | "lastName" | "nick" | "cid" | "email" | "password" | "acceptanceYear" | "language"
  >(create.error);
  const otherError =
    create.error && Object.keys(errors).length === 0 ? errorMessage(create.error) : undefined;

  // Only admins create users, which Gamma checks.
  if (!user?.admin) {
    return <UnauthorizedPage />;
  }

  async function submit(form: HTMLFormElement, { leadTo }: ActionContext) {
    const values = formValues(form, [
      "firstName",
      "lastName",
      "nick",
      "cid",
      "email",
      "password",
      "acceptanceYear",
      "language",
    ]);
    const { id } = await create.mutateAsync({
      ...values,
      acceptanceYear: Number(values.acceptanceYear),
    });
    await refreshPeople(queryClient);
    // Not once the admin has started to go elsewhere meanwhile.
    await leadTo(() => navigate({ to: "/users/$id", params: { id } }));
  }

  return (
    <Page width="narrow" back={{ to: "/users", label: "People" }} title="Create user">
      <RpcForm onSave={submit} noValidate>
        <Card>
          <CardContent>
            <div className="flex flex-col gap-5">
              <FormFields columns={2}>
                <Field label="First name" error={errors.firstName}>
                  {(control) => <Input {...control} name="firstName" autoComplete="off" />}
                </Field>
                <Field label="Last name" error={errors.lastName}>
                  {(control) => <Input {...control} name="lastName" autoComplete="off" />}
                </Field>
                <Field label="Nick" error={errors.nick}>
                  {(control) => <Input {...control} name="nick" autoComplete="off" />}
                </Field>
                <Field label="Cid" error={errors.cid}>
                  {(control) => <Input {...control} name="cid" autoComplete="off" />}
                </Field>
                <Field label="Email" error={errors.email}>
                  {(control) => (
                    <EmailInput {...control} name="email" type="email" autoComplete="off" />
                  )}
                </Field>
                <Field label="Password" error={errors.password}>
                  {(control) => (
                    <Input
                      {...control}
                      name="password"
                      type="password"
                      autoComplete="new-password"
                    />
                  )}
                </Field>
              </FormFields>
              <AcceptanceYearField
                label="Which year did the user start at IT?"
                defaultValue={thisYear}
                errors={errors}
              />
              <LanguageField
                label="What language does the user prefer?"
                defaultValue="SV"
                errors={errors}
              />
              {otherError ? (
                <div role="alert">
                  <FieldError>{otherError}</FieldError>
                </div>
              ) : null}
            </div>
          </CardContent>
          <CardFooter>
            <Button type="submit">Create user</Button>
          </CardFooter>
        </Card>
      </RpcForm>
    </Page>
  );
}
