import { createFileRoute, redirect, useRouter, useRouterState } from "@tanstack/react-router";
import { useState } from "react";
import { RegistrationLinkBad } from "@/components/signin/messages";
import { DetailsStep, EmailStep } from "@/components/signin/registration";
import { rawSearch, useSearchParam } from "@/components/signin/search";
import { loadSecretStep, useSecretStep } from "@/components/security/data";
import { RegistrationService } from "@/gen/gamma/web/v1/signin_pb";
import { samePath } from "@/lib/rpc";
import { secretRoute } from "@/lib/secret-route";

const EMAIL_TAKEN =
  "Please double check what you have entered. Please send an email to ita@chalmers.it if your issues persist.";

/**
 * The registration link. It first asks for the email, then for the code mailed to it (see
 * confirm-email), and only then for the rest of the account.
 */
export const Route = createFileRoute("/_standalone/register/")({
  ...secretRoute,
  loader: async ({ context, ...load }) => {
    const search = rawSearch(load.location);
    const registration = await loadSecretStep(
      context.queryClient,
      load,
      RegistrationService.method.getRegistration,
      { token: search.get("token") ?? "", changeEmail: search.has("change-email") },
    );
    const href =
      registration.step.case === "location" ? samePath(registration.step.value) : undefined;
    if (href !== undefined) {
      throw redirect({ href });
    }
  },
  component: Register,
});

function Register() {
  const token = useSearchParam("token");
  const changeEmail = useRouterState({
    select: (state) => rawSearch(state.location).has("change-email"),
  });
  const { step } = useSecretStep(RegistrationService.method.getRegistration, {
    token,
    changeEmail,
  });
  const router = useRouter();
  const [emailError, setEmailError] = useState<string>();

  switch (step.case) {
    case "email":
      return (
        <EmailStep key={emailError} token={token} email={step.value.email} error={emailError} />
      );
    case "details":
      return (
        <DetailsStep
          token={token}
          details={step.value}
          onEmailTaken={() => {
            // The registration was given up, so the email is asked for again.
            setEmailError(EMAIL_TAKEN);
            void router.invalidate();
          }}
        />
      );
    default:
      return <RegistrationLinkBad />;
  }
}
