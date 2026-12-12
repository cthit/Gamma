import { createFileRoute } from "@tanstack/react-router";
import {
  CancelAndSignOut,
  CheckboxChoice,
  CodeField,
  FlagMessages,
  FooterLinks,
  StepHeading,
  THROTTLED,
} from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { loadStep, useSearchFlags } from "@/components/signin/search";
import { Button } from "@/components/ui/button";
import { SignInStepService } from "@/gen/gamma/web/v1/signin_pb";
import { NativeForm } from "@/lib/forms";

export const Route = createFileRoute("/_standalone/login/email")({
  loader: ({ context, ...load }) =>
    loadStep(context.queryClient, load, SignInStepService.method.getEmailCodeStep, {}),
  component: EmailCode,
});

function EmailCode() {
  const flags = useSearchFlags([
    "throttle",
    "too-many-codes",
    "expired",
    "resent",
    "not-sent",
    "wait",
    "error",
  ]);
  const { maskedEmail, sent, trustedDays } = Route.useLoaderData();
  const has = (flag: (typeof flags)[number]) => flags.includes(flag);
  const tooManyCodes = has("too-many-codes");
  const notSent = has("not-sent") || (!sent && !tooManyCodes);

  return (
    <SignInCard
      footer={
        <>
          <p>
            Can't get into your email, or need help getting into your account? Contact{" "}
            <a className="link" href="mailto:ita@chalmers.it">
              IT support
            </a>
            .
          </p>
          <FooterLinks>
            <a className="link" href="/login/recovery">
              Use your recovery key
            </a>
          </FooterLinks>
          <CancelAndSignOut />
        </>
      }
    >
      <NativeForm action="/login/email" className="flex flex-col gap-4">
        <StepHeading>Check your email</StepHeading>
        <FlagMessages
          flags={[
            ...flags.filter((flag) => flag === "throttle" || flag === "too-many-codes"),
            ...(notSent ? (["not-sent"] as const) : []),
            ...(has("expired") && sent && !notSent ? (["expired"] as const) : []),
            ...(has("resent") && sent && !has("expired") && !notSent && !has("wait")
              ? (["resent"] as const)
              : []),
            ...(has("wait") && !notSent ? (["wait"] as const) : []),
          ]}
          messages={{
            throttle: { tone: "danger", text: THROTTLED },
            "too-many-codes": {
              tone: "danger",
              text: 'Too many wrong codes. Try again tomorrow, or sign in with a passkey or your recovery key. Resetting your password with "Forgot password" also lifts this limit, if email recovery is on.',
            },
            "not-sent": {
              tone: "danger",
              text: sent
                ? "Too many codes have been sent to your email today, so we didn't send a new one. Use the latest code you got."
                : "Too many codes have been sent to your email today. Try again tomorrow, or sign in with a passkey or your recovery key.",
            },
            expired: { tone: "warning", text: "That code had expired, so we sent you a new one." },
            resent: { tone: "success", text: "We sent you a new code." },
            wait: {
              tone: "warning",
              text: "Wait a little before asking for another code. It can take a minute for the email to arrive.",
            },
          }}
        />
        {sent && maskedEmail ? (
          <p>
            Enter the six digit code we sent to <strong>{maskedEmail}</strong>.
          </p>
        ) : null}
        <p>
          Your account has no authenticator app, so signing in with a password also needs a code
          from your email.
        </p>
        <CodeField
          error={
            has("error")
              ? "That code wasn't right. Check that you used the latest email and try again."
              : undefined
          }
        />
        <CheckboxChoice
          name="remember"
          label={`Don't ask for a code on this browser for ${trustedDays} days`}
        />
        <Button type="submit" className="w-full">
          Continue
        </Button>
      </NativeForm>
      <NativeForm action="/login/email/resend">
        <Button type="submit" variant="secondary" size="sm">
          Send a new code
        </Button>
      </NativeForm>
    </SignInCard>
  );
}
