import { createFileRoute } from "@tanstack/react-router";
import { RecoveryKeyInput } from "@/components/private-fields";
import { FlagMessages, FooterLinks, StepHeading, THROTTLED } from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { useSearchFlags } from "@/components/signin/search";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Field, NativeForm } from "@/lib/forms";

export const Route = createFileRoute("/_standalone/login/recovery")({
  component: Recovery,
});

function Recovery() {
  const flags = useSearchFlags(["throttle", "error"]);
  return (
    <SignInCard
      footer={
        <FooterLinks>
          <a className="link" href="/login">
            Back to signing in
          </a>
        </FooterLinks>
      }
    >
      <NativeForm action="/login/recovery" className="flex flex-col gap-4">
        <StepHeading>Use your recovery key</StepHeading>
        <FlagMessages flags={flags} messages={{ throttle: { tone: "danger", text: THROTTLED } }} />
        <p>
          Your recovery key lets you set up a new way to sign in. It removes your passkeys, password
          and authenticator app, and signs you out everywhere. It stops working once you have set up
          a new way to sign in.
        </p>
        <Field label="Cid or email">
          {(control) => (
            <Input {...control} name="username" type="text" autoComplete="username" required />
          )}
        </Field>
        <Field
          label="Recovery key"
          error={
            flags.includes("error")
              ? "That cid, email or recovery key wasn't right. Admins can't use recovery keys, ask another admin instead."
              : undefined
          }
        >
          {(control) => <RecoveryKeyInput {...control} />}
        </Field>
        <Button type="submit" className="w-full">
          Continue
        </Button>
      </NativeForm>
    </SignInCard>
  );
}
