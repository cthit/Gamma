import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { refreshDirectory } from "@/lib/refresh-directory";
import { AcceptanceYearField, LanguageField } from "@/components/people/user-fields";
import { EmailInput } from "@/components/private-fields";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { FormFields } from "@/components/form-actions";
import { PeopleService } from "@/gen/gamma/web/v1/people_pb";
import { Field, FieldError } from "@/lib/forms";
import { everyFailureShownInPlace } from "@/lib/failures";
import { formValues } from "@/lib/form-submit";
import { callFor, errorMessage, fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { toast } from "@/lib/toast";
import { RouteError } from "@/components/route-error";

export const Route = createFileRoute("/_app/users/$id/edit")({
  loader: {
    handler: ({ params, ...load }) =>
      callFor(load, PeopleService.method.getUserForEdit, { id: params.id }),
    staleReloadMode: "blocking",
  },
  preload: false,
  gcTime: 0,
  errorComponent: ({ error }) => <RouteError error={error} />,
  component: EditUser,
});

function EditUser() {
  const { id } = Route.useParams();
  const user = Route.useLoaderData();
  const [loaded] = useState({
    nick: user.nick,
    firstName: user.firstName,
    lastName: user.lastName,
    email: user.email,
    acceptanceYear: user.acceptanceYear,
    language: user.language,
  });
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const update = useMutation(PeopleService.method.updateUser, {
    meta: everyFailureShownInPlace,
  });
  const errors = fieldErrors<
    "nick" | "firstName" | "lastName" | "email" | "acceptanceYear" | "language"
  >(update.error);
  const otherError =
    update.error && Object.keys(errors).length === 0 ? errorMessage(update.error) : undefined;

  async function save(form: HTMLFormElement) {
    const values = formValues(form, [
      "nick",
      "firstName",
      "lastName",
      "email",
      "acceptanceYear",
      "language",
    ]);
    await update.mutateAsync({
      id,
      ...values,
      acceptanceYear: Number(values.acceptanceYear),
      loaded,
    });
    await refreshDirectory(queryClient, "all");
    toast.success("User updated");
  }

  return (
    <RpcForm
      onSave={save}
      onSaved={() => void navigate({ to: "/users/$id", params: { id } })}
      noValidate
    >
      <Card>
        <CardHeader>
          <CardTitle>User details</CardTitle>
        </CardHeader>
        <CardContent>
          <div className="flex flex-col gap-5">
            <Field label="Nick" error={errors.nick}>
              {(control) => <Input {...control} name="nick" defaultValue={loaded.nick} />}
            </Field>
            <FormFields columns={2}>
              <Field label="First name" error={errors.firstName}>
                {(control) => (
                  <Input {...control} name="firstName" defaultValue={loaded.firstName} />
                )}
              </Field>
              <Field label="Last name" error={errors.lastName}>
                {(control) => <Input {...control} name="lastName" defaultValue={loaded.lastName} />}
              </Field>
            </FormFields>
            <Field label="Email" error={errors.email}>
              {(control) => (
                <EmailInput {...control} name="email" type="email" defaultValue={loaded.email} />
              )}
            </Field>
            <p className="-mt-2 text-meta text-muted-foreground">
              Changing the email turns email recovery off until the user verifies the address. To
              restore access, use Reset sign-in.
            </p>
            <AcceptanceYearField
              label="Which year did you start at IT?"
              defaultValue={loaded.acceptanceYear}
              errors={errors}
            />
            <LanguageField label="Language" defaultValue={loaded.language} errors={errors} />
            {otherError ? (
              <div role="alert">
                <FieldError>{otherError}</FieldError>
              </div>
            ) : null}
          </div>
        </CardContent>
        <CardFooter>
          <Button
            variant="secondary"
            onClick={() => void navigate({ to: "/users/$id", params: { id } })}
          >
            Cancel
          </Button>
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}
