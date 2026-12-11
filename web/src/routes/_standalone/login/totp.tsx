import { createFileRoute } from "@tanstack/react-router";
import {
  CancelAndSignOut,
  CodeField,
  FlagMessages,
  FooterLinks,
  StepHeading,
  THROTTLED,
} from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { useSearchFlags } from "@/components/signin/search";
import { Button } from "@/components/ui/button";
import { NativeForm } from "@/lib/forms";

/** The authenticator app step, after the password. Posted to Gamma's TOTP sign-in filter. */
export const Route = createFileRoute("/_standalone/login/totp")({
  component: Totp,
});

function Totp() {
  const flags = useSearchFlags(["throttle", "too-many-codes", "error"]);
  return (
    <SignInCard
      footer={
        <>
          <FooterLinks>
            <a className="link" href="/login/recovery">
              Lost your phone? Use your recovery key
            </a>
          </FooterLinks>
          <CancelAndSignOut />
        </>
      }
    >
      <NativeForm action="/login/totp" className="flex flex-col gap-4">
        <StepHeading>Enter the code from your authenticator app</StepHeading>
        <FlagMessages
          flags={flags}
          messages={{
            throttle: { tone: "danger", text: THROTTLED },
            "too-many-codes": {
              tone: "danger",
              text: 'Too many wrong codes. Try again later or use your recovery key. Resetting your password with "Forgot password" also lifts this limit, if email recovery is on.',
            },
          }}
        />
        <CodeField
          error={
            flags.includes("error")
              ? "That code wasn't right, or has already been used. Wait for a new code and try again."
              : undefined
          }
        />
        <Button type="submit" className="w-full">
          Continue
        </Button>
      </NativeForm>
    </SignInCard>
  );
}
