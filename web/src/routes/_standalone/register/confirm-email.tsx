import { useMutation } from "@connectrpc/connect-query";
import { createFileRoute, redirect, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { PrivateEmail } from "@/components/private-fields";
import { RegistrationLinkBad, RegistrationStopped } from "@/components/signin/messages";
import { CodeField, FlagMessages, FormError, StepHeading } from "@/components/signin/parts";
import { CancelRegistration } from "@/components/signin/registration";
import { loadSecretStep, useSecretStep } from "@/components/security/data";
import { changeEmailHref } from "@/components/signin/registration-links";
import { SignInCard } from "@/components/sign-in-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import {
  ConfirmRegistrationEmailResponse_Result as ConfirmResult,
  RegistrationService,
  ResendRegistrationCodeResponse_Result as ResendResult,
} from "@/gen/gamma/web/v1/signin_pb";
import { everyFailureShownInPlace } from "@/lib/failures";
import { formValues } from "@/lib/form-submit";
import { errorMessage, samePath } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useSecretMutation } from "@/lib/secret-mutation";
import { secretRoute } from "@/lib/secret-route";

/** The code mailed to the email of a registration. Only the browser that gave the email sees it. */
export const Route = createFileRoute("/_standalone/register/confirm-email")({
  ...secretRoute,
  loader: async ({ context, ...load }) => {
    const confirmation = await loadSecretStep(
      context.queryClient,
      load,
      RegistrationService.method.getEmailConfirmation,
      {},
    );
    const href = confirmation.location === undefined ? undefined : samePath(confirmation.location);
    if (href !== undefined) {
      throw redirect({ href });
    }
  },
  component: ConfirmEmail,
});

type Message = "too-many-sent" | "expired" | "resent" | "wait";

function ConfirmEmail() {
  const { email, token } = useSecretStep(RegistrationService.method.getEmailConfirmation, {});
  const navigate = useNavigate();
  const [message, setMessage] = useState<Message>();
  const [wrongCode, setWrongCode] = useState(false);
  const [ended, setEnded] = useState<"stopped" | "bad-link">();
  // A new key empties the code field, like the page did when it was loaded again.
  const [attempt, setAttempt] = useState(0);

  const confirm = useSecretMutation(RegistrationService.method.confirmRegistrationEmail, {
    meta: everyFailureShownInPlace,
    onSuccess: async ({ result, location }, { leadTo }) => {
      setMessage(undefined);
      setWrongCode(false);
      setAttempt((count) => count + 1);
      switch (result) {
        case ConfirmResult.CONFIRMED:
        case ConfirmResult.NO_REGISTRATION:
          await leadTo(() => navigate({ href: samePath(location) ?? "/activate-cid" }));
          break;
        case ConfirmResult.WRONG_CODE:
          setWrongCode(true);
          break;
        case ConfirmResult.EXPIRED:
          setMessage("expired");
          break;
        case ConfirmResult.STOPPED:
          setEnded("stopped");
          break;
        default:
          setEnded("bad-link");
      }
    },
  });

  if (ended === "stopped") {
    return <RegistrationStopped />;
  }
  if (ended === "bad-link") {
    return <RegistrationLinkBad />;
  }
  return (
    <SignInCard
      footer={
        <>
          <ResendCode
            onResent={(shown) => {
              setWrongCode(false);
              setMessage(shown);
            }}
          />
          <CancelRegistration text="On a shared computer? Cancelling deletes what you entered and ends the registration link." />
        </>
      }
    >
      <RpcForm
        className="flex flex-col gap-4"
        onSave={(form) => {
          const { code } = formValues(form, ["code"]);
          return confirm.mutateAsync({ code });
        }}
      >
        <StepHeading>Confirm your email</StepHeading>
        <FlagMessages
          flags={message ? [message] : []}
          messages={{
            "too-many-sent": {
              tone: "danger",
              text: (
                <>
                  No more codes can be mailed for this registration link. Use the latest code you
                  got, or{" "}
                  <a className="link" href="/activate-cid">
                    request a new registration link
                  </a>
                  .
                </>
              ),
            },
            expired: {
              tone: "warning",
              text: "That code has expired. Send a new code and try again.",
            },
            resent: { tone: "success", text: "We sent you a new code." },
            wait: {
              tone: "warning",
              text: "Wait a little before asking for another code. It can take a minute for the email to arrive.",
            },
          }}
        />
        <p>
          Enter the six digit code we sent to{" "}
          <strong>
            <PrivateEmail email={email} />
          </strong>
          . Once your email is confirmed, you fill in the rest of your account.
        </p>
        <p>
          Not the right email?{" "}
          <a className="link" href={changeEmailHref(token)}>
            Use a different email
          </a>
          .
        </p>
        <CodeField
          key={attempt}
          error={
            wrongCode
              ? "That code wasn't right. Check that you used the latest email and try again."
              : undefined
          }
        />
        <FormError>{confirm.error ? errorMessage(confirm.error) : undefined}</FormError>
        <Button type="submit" className="w-full">
          Confirm email
        </Button>
      </RpcForm>
    </SignInCard>
  );
}

/**
 * Mails a new code. It is an action of the step's card (see SignInCard): the code can't be resent
 * while the step saves, nor the step saved while it is.
 */
function ResendCode({ onResent }: { onResent: (message: Message) => void }) {
  const navigate = useNavigate();
  const resend = useMutation(RegistrationService.method.resendRegistrationCode, {
    meta: everyFailureShownInPlace,
  });
  return (
    <div className="flex flex-col items-start gap-3">
      <ActionButton
        variant="secondary"
        size="sm"
        action={async ({ leadTo }) => {
          const { result } = await resend.mutateAsync({});
          switch (result) {
            case ResendResult.RESENT:
              onResent("resent");
              break;
            case ResendResult.WAIT:
              onResent("wait");
              break;
            case ResendResult.TOO_MANY_SENT:
              onResent("too-many-sent");
              break;
            default:
              await leadTo(() => navigate({ href: "/activate-cid" }));
          }
        }}
      >
        Send a new code
      </ActionButton>
      <p>
        Didn't get the code, or need help? Contact{" "}
        <a className="link" href="mailto:ita@chalmers.it">
          IT support
        </a>
        .
      </p>
      <FormError>{resend.error ? errorMessage(resend.error) : undefined}</FormError>
    </div>
  );
}
