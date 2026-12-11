import { rawSearch, useSearchParam } from "@/components/signin/search";
import { loadSecretStep, useSecretStep } from "@/components/security/data";
import { createFileRoute } from "@tanstack/react-router";
import { useState } from "react";
import { PasswordResetLinkBad } from "@/components/signin/messages";
import { CheckboxChoice, Divider, FormError, StepHeading } from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { PasswordResetService } from "@/gen/gamma/web/v1/signin_pb";
import { Field, NativeForm } from "@/lib/forms";
import { everyFailureShownInPlace } from "@/lib/failures";
import { formValues } from "@/lib/form-submit";
import { errorMessage, loadPage } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useSecretMutation } from "@/lib/secret-mutation";
import { secretRoute } from "@/lib/secret-route";

/** The link mailed to reset a password, or to set up a passkey instead. */
export const Route = createFileRoute("/_standalone/forgot-password/finalize/")({
  ...secretRoute,
  loader: async ({ context, ...load }) => {
    await loadSecretStep(context.queryClient, load, PasswordResetService.method.getPasswordReset, {
      token: rawSearch(load.location).get("token") ?? "",
    });
  },
  component: FinalizeForgotPassword,
});

function FinalizeForgotPassword() {
  const token = useSearchParam("token");
  const reset = useSecretStep(PasswordResetService.method.getPasswordReset, { token });
  // A new key empties the password fields after an error, like the page did when it was loaded again.
  const [attempt, setAttempt] = useState(0);
  const finish = useSecretMutation(PasswordResetService.method.finishPasswordReset, {
    onSuccess: () => loadPage("/login?password-reset"),
    meta: everyFailureShownInPlace,
  });

  if (!reset.valid) {
    return <PasswordResetLinkBad />;
  }
  const passkey = reset.canSetUpPasskey;
  return (
    <SignInCard>
      {passkey ? (
        <section className="flex flex-col gap-4">
          <StepHeading>Sign in with a passkey (recommended)</StepHeading>
          <p>
            Instead of a new password, add a passkey: your phone, a security key or your computer's
            fingerprint reader or PIN. No password to remember, and it can't be phished.
          </p>
          <p>
            <strong>
              Starting recovery removes your old passkeys and password and revokes your previous
              Gamma sessions.
            </strong>
          </p>
          <NativeForm action="/forgot-password/finalize/passkey">
            <input type="hidden" name="token" value={token} />
            <Button type="submit" className="w-full">
              Set up a passkey
            </Button>
          </NativeForm>
        </section>
      ) : null}
      {passkey ? <Divider>or</Divider> : null}
      <RpcForm
        key={attempt}
        className="flex flex-col gap-4"
        onSave={async (form) => {
          const values = formValues(form, ["password", "confirmPassword"]);
          const remember = new FormData(form).has("remember");
          try {
            await finish.mutateAsync({
              token,
              password: values.password,
              confirmPassword: values.confirmPassword,
              remember,
            });
          } catch (error) {
            setAttempt((count) => count + 1);
            throw error;
          }
        }}
      >
        <StepHeading>
          {passkey ? "Or choose a new password" : "Finalize resetting password"}
        </StepHeading>
        <p>
          Resetting your password removes old passkeys and revokes your previous Gamma sessions. If
          you use an authenticator app, it is still required.
        </p>
        <Field label="Password">
          {(control) => (
            <Input {...control} name="password" type="password" autoComplete="new-password" />
          )}
        </Field>
        <Field label="Confirm password">
          {(control) => (
            <Input
              {...control}
              name="confirmPassword"
              type="password"
              autoComplete="new-password"
            />
          )}
        </Field>
        {passkey ? (
          <CheckboxChoice
            name="remember"
            label={`Don't ask for an email code on this browser for ${reset.trustedDays} days`}
          />
        ) : null}
        <FormError>{finish.error ? errorMessage(finish.error) : undefined}</FormError>
        <Button type="submit" variant={passkey ? "secondary" : "default"} className="w-full">
          Reset password
        </Button>
      </RpcForm>
    </SignInCard>
  );
}
