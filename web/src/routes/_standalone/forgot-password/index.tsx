import { useMutation } from "@connectrpc/connect-query";
import { createFileRoute } from "@tanstack/react-router";
import { EmailInput } from "@/components/private-fields";
import { FormError, StepHeading } from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { Button } from "@/components/ui/button";
import { Separator } from "@/components/ui/separator";
import { PasswordResetService } from "@/gen/gamma/web/v1/signin_pb";
import { Field } from "@/lib/forms";
import { everyFailureShownInPlace } from "@/lib/failures";
import { formValues } from "@/lib/form-submit";
import { errorMessage, fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";

/** Asks for a link to reset the password. Whether the account exists is never told. */
export const Route = createFileRoute("/_standalone/forgot-password/")({
  component: ForgotPassword,
});

function ForgotPassword() {
  const request = useMutation(PasswordResetService.method.requestPasswordReset, {
    meta: everyFailureShownInPlace,
  });
  const errors = fieldErrors<"cidOrEmail">(request.error);

  return (
    <SignInCard>
      <RpcForm
        className="flex flex-col gap-4"
        onSave={(form) => {
          const { cidOrEmail } = formValues(form, ["cidOrEmail"]);
          return request.mutateAsync({ cidOrEmail });
        }}
      >
        <StepHeading>Reset password</StepHeading>
        {request.isSuccess ? (
          <div role="status" className="flex flex-col gap-3">
            <p>
              <b>You should have received an email with a link for resetting your password.</b>
            </p>
            <p>
              Please check your spam email if you can't find it. You might also have typed your
              cid/email incorrectly.
            </p>
            <p>
              If you're certain that you've entered your CID or email correctly but still haven't
              received the password recovery email, it could be due to a rate limit. If you suspect
              this to be the case, please reach out to{" "}
              <a className="link" href="mailto:ita@chalmers.it">
                IT support
              </a>{" "}
              for further assistance.
            </p>
            <Separator />
          </div>
        ) : null}
        <p>Please enter your cid or email to begin the reset process.</p>
        <Field label="Cid or Email" error={errors.cidOrEmail}>
          {(control) => (
            <EmailInput {...control} name="cidOrEmail" type="text" autoComplete="username" />
          )}
        </Field>
        <FormError>
          {request.error && !errors.cidOrEmail ? errorMessage(request.error) : undefined}
        </FormError>
        <Button type="submit" className="w-full">
          Reset password
        </Button>
      </RpcForm>
    </SignInCard>
  );
}
