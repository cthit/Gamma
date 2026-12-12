import { createFileRoute } from "@tanstack/react-router";
import { EmailInput } from "@/components/private-fields";
import { FlagMessages, FooterLinks, StepHeading, THROTTLED } from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { useSearchFlags } from "@/components/signin/search";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { Field, NativeForm } from "@/lib/forms";

/** Signing in with a recovery key, which starts setting up a new way to sign in. */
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
            <EmailInput {...control} name="username" type="text" autoComplete="username" required />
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
          {(control) => (
            <Textarea
              {...control}
              name="recoveryKey"
              rows={4}
              autoComplete="off"
              autoCapitalize="characters"
              spellCheck={false}
              required
              className="min-h-28 bg-card font-mono [field-sizing:fixed]"
            />
          )}
        </Field>
        <Button type="submit" className="w-full">
          Continue
        </Button>
      </NativeForm>
    </SignInCard>
  );
}
