import { useMutation } from "@connectrpc/connect-query";
import { useNavigate } from "@tanstack/react-router";
import { useId, useState } from "react";
import { EmailInput, PrivateEmail } from "@/components/private-email";
import { RegistrationLinkBad } from "@/components/signin/messages";
import { changeEmailHref } from "@/components/signin/registration-links";
import { CheckboxChoice, FormError, StepHeading } from "@/components/signin/parts";
import { UserAgreementText } from "@/components/signin/user-agreement";
import { SignInCard } from "@/components/sign-in-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { RadioGroup, RadioGroupItem } from "@/components/ui/radio-group";
import { Separator } from "@/components/ui/separator";
import { RegistrationService, type RegistrationDetailsStep } from "@/gen/gamma/web/v1/signin_pb";
import { Field } from "@/lib/forms";
import { formValues } from "@/lib/form-submit";
import { everyFailureShownInPlace } from "@/lib/failures";
import { RpcForm } from "@/lib/rpc-form";
import { errorMessage, fieldErrors, loadNextPage } from "@/lib/rpc";
import { useSecretMutation } from "@/lib/secret-mutation";

/**
 * Deletes what was entered and ends the registration link, for example on a shared computer. It is
 * an action of the step's card (see SignInCard), so it can't end the registration while the step
 * saves, such as while the account is created with the link.
 */
export function CancelRegistration({ text }: { text: string }) {
  const navigate = useNavigate();
  const cancel = useMutation(RegistrationService.method.cancelRegistration, {
    meta: everyFailureShownInPlace,
  });
  return (
    <div className="flex flex-col items-start gap-3">
      <p>{text}</p>
      <ActionButton
        variant="secondary"
        size="sm"
        action={async ({ leadTo }) => {
          await cancel.mutateAsync({});
          await leadTo(() => navigate({ href: "/activate-cid?cancelled" }));
        }}
      >
        Cancel registration
      </ActionButton>
      <FormError>{cancel.error ? errorMessage(cancel.error) : undefined}</FormError>
    </div>
  );
}

/** The first step of the registration link: the email that the account should use. */
export function EmailStep({
  token,
  email,
  error,
}: {
  token: string;
  email: string;
  /** Why the email has to be given again. */
  error?: string | undefined;
}) {
  const navigate = useNavigate();
  const [badLink, setBadLink] = useState(false);
  const start = useSecretMutation(RegistrationService.method.startRegistration, {
    meta: everyFailureShownInPlace,
    onSuccess: async (response, { leadTo }) => {
      if (response.badLink) {
        setBadLink(true);
      } else {
        await leadTo(() => navigate({ href: "/register/confirm-email" }));
      }
    },
  });
  const errors = fieldErrors<"email">(start.error);

  if (badLink) {
    return <RegistrationLinkBad />;
  }
  return (
    <SignInCard>
      <RpcForm
        className="flex flex-col gap-4"
        onSave={(form) => {
          const { email: given } = formValues(form, ["email"]);
          return start.mutateAsync({ token, email: given });
        }}
      >
        <StepHeading>Create your account</StepHeading>
        <p>
          Start with the email your account should use, other than your student email. We send a
          code to it, and you fill in the rest of your account once it's confirmed.
        </p>
        <Field label="Non student email" error={errors.email}>
          {(control) => (
            <EmailInput
              {...control}
              name="email"
              type="email"
              autoComplete="email"
              defaultValue={email}
            />
          )}
        </Field>
        <FormError>
          {start.error && !errors.email
            ? errorMessage(start.error)
            : start.isIdle
              ? error
              : undefined}
        </FormError>
        <Button type="submit" className="w-full">
          Send code
        </Button>
      </RpcForm>
    </SignInCard>
  );
}

/** The rest of the account, once its email is confirmed. */
export function DetailsStep({
  token,
  details,
  onEmailTaken,
}: {
  token: string;
  details: RegistrationDetailsStep;
  onEmailTaken: () => void;
}) {
  const navigate = useNavigate();
  const [signInMethod, setSignInMethod] = useState("passkey");
  const [badLink, setBadLink] = useState(false);
  const methodId = useId();
  const create = useSecretMutation(RegistrationService.method.createAccount, {
    meta: everyFailureShownInPlace,
    onSuccess: async (response, { leadTo }) => {
      switch (response.result.case) {
        case "location":
          // Creating the account may start a new session, so the next page is loaded in full. The
          // account is made, so the form stays done, also should the page not open.
          await loadNextPage(response.result.value);
          break;
        case "badLink":
          setBadLink(true);
          break;
        case "emailTaken":
          onEmailTaken();
          break;
        default:
          await leadTo(() => navigate({ href: "/activate-cid" }));
      }
    },
  });
  const errors = fieldErrors<
    | "nick"
    | "firstName"
    | "lastName"
    | "password"
    | "confirmPassword"
    | "acceptanceYear"
    | "language"
  >(create.error);
  const hasFieldErrors = Object.keys(errors).length > 0;
  const years = Array.from(
    { length: details.currentYear - 2001 + 1 },
    (_, index) => details.currentYear - index,
  );

  if (badLink) {
    return <RegistrationLinkBad />;
  }
  return (
    <SignInCard
      wide
      footer={
        <CancelRegistration text="On a shared computer? Cancelling deletes your email from this registration and ends the registration link." />
      }
    >
      <RpcForm
        className="flex flex-col gap-4"
        onSave={(form) => {
          const values = formValues(form, [
            "password",
            "confirmPassword",
            "nick",
            "firstName",
            "lastName",
            "acceptanceYear",
            "language",
          ]);
          const checked = new FormData(form);
          const request = {
            token,
            signInMethod,
            password: values.password,
            confirmPassword: values.confirmPassword,
            nick: values.nick,
            firstName: values.firstName,
            lastName: values.lastName,
            acceptanceYear: Number(values.acceptanceYear),
            language: values.language,
            acceptUserAgreement: checked.has("acceptUserAgreement"),
            remember: signInMethod === "password" && checked.has("remember"),
          };
          return create.mutateAsync(request);
        }}
      >
        <StepHeading>Finish setting up your account</StepHeading>
        <p>
          Your email{" "}
          <strong>
            <PrivateEmail email={details.email} />
          </strong>{" "}
          is confirmed.{" "}
          <a className="link" href={changeEmailHref(token)}>
            Use a different email
          </a>
        </p>
        <Field label="Nick" error={errors.nick}>
          {(control) => <Input {...control} name="nick" type="text" autoComplete="nickname" />}
        </Field>
        <Field label="First name" error={errors.firstName}>
          {(control) => (
            <Input {...control} name="firstName" type="text" autoComplete="given-name" />
          )}
        </Field>
        <Field label="Last name" error={errors.lastName}>
          {(control) => (
            <Input {...control} name="lastName" type="text" autoComplete="family-name" />
          )}
        </Field>
        <fieldset className="flex flex-col gap-3">
          <legend className="mb-3 text-sm font-medium">How do you want to sign in?</legend>
          <RadioGroup value={signInMethod} onValueChange={setSignInMethod} className="gap-3">
            <div className="flex items-start gap-3">
              <RadioGroupItem id={`${methodId}-passkey`} value="passkey" className="mt-1 size-5" />
              <label htmlFor={`${methodId}-passkey`} className="cursor-pointer">
                <strong>With a passkey (recommended)</strong>
                <br />
                Your phone, a security key or your computer's fingerprint reader or PIN. No password
                to remember, and it can't be phished. You add it right after creating your account.
              </label>
            </div>
            <div className="flex items-start gap-3">
              <RadioGroupItem
                id={`${methodId}-password`}
                value="password"
                className="mt-1 size-5"
              />
              <label htmlFor={`${methodId}-password`} className="cursor-pointer">
                <strong>With a password</strong>
                <br />
                You can add a passkey or an authenticator app later.
              </label>
            </div>
          </RadioGroup>
        </fieldset>
        <div
          hidden={signInMethod !== "password"}
          className="flex flex-col gap-4 [&[hidden]]:hidden"
        >
          <Field label="Password" error={errors.password}>
            {(control) => (
              <Input {...control} name="password" type="password" autoComplete="new-password" />
            )}
          </Field>
          <Field label="Confirm password" error={errors.confirmPassword}>
            {(control) => (
              <Input
                {...control}
                name="confirmPassword"
                type="password"
                autoComplete="new-password"
              />
            )}
          </Field>
          <CheckboxChoice
            name="remember"
            label={`Don't ask for an email code on this browser for ${details.trustedDays} days`}
          />
        </div>
        <Field label="Which year did the user start at IT?" error={errors.acceptanceYear}>
          {(control) => (
            <NativeSelect {...control} name="acceptanceYear" defaultValue={details.currentYear}>
              {years.map((year) => (
                <NativeSelectOption key={year} value={year}>
                  {year}
                </NativeSelectOption>
              ))}
            </NativeSelect>
          )}
        </Field>
        <Field label="What language does the user prefer?" error={errors.language}>
          {(control) => (
            <NativeSelect {...control} name="language" defaultValue="SV">
              <NativeSelectOption value="SV">Swedish</NativeSelectOption>
              <NativeSelectOption value="EN">English</NativeSelectOption>
            </NativeSelect>
          )}
        </Field>
        <Separator className="my-2" />
        <section aria-labelledby={`${methodId}-agreement`} className="flex flex-col gap-4">
          <h2 id={`${methodId}-agreement`} className="text-heading">
            User agreement
          </h2>
          <div className="max-h-80 overflow-y-auto rounded-md border bg-muted px-4 py-3 text-sm">
            <UserAgreementText />
          </div>
          <CheckboxChoice name="acceptUserAgreement" label="I accept the user agreement" />
        </section>
        <FormError>
          {create.error && !hasFieldErrors ? errorMessage(create.error) : undefined}
        </FormError>
        <Button type="submit" className="w-full">
          Create account
        </Button>
      </RpcForm>
    </SignInCard>
  );
}
