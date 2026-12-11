import { Link } from "@tanstack/react-router";
import { useState } from "react";
import { CopyButton } from "@/components/security/copy-button";
import { StepCard } from "@/components/security/step-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { Textarea } from "@/components/ui/textarea";
import { RecoveryKeyPurpose } from "@/gen/gamma/web/v1/security_pb";
import { Field } from "@/lib/forms";

const purposes: Record<RecoveryKeyPurpose, string> = {
  [RecoveryKeyPurpose.UNSPECIFIED]: "",
  [RecoveryKeyPurpose.DISABLE_EMAIL_RECOVERY]:
    "Before email recovery is turned off, save this recovery key. It is how you get back in if you can't sign in.",
  [RecoveryKeyPurpose.ENABLE_TOTP]:
    "Save this recovery key. It lets you back in if you lose the phone with your authenticator app.",
  [RecoveryKeyPurpose.REPLACE]:
    "This is your new recovery key. If you had one before, it stops working once you have saved this one.",
  [RecoveryKeyPurpose.SIGN_IN_SETUP]:
    "Save this recovery key. It is how you get back in if you can't sign in, since email recovery is off.",
};

/** Where the steps of saving a recovery key are, on the security page and while setting up sign-in. */
const steps = {
  security: {
    key: "/me/security/recovery-key",
    confirm: "/me/security/recovery-key/confirm",
  },
  setup: {
    key: "/sign-in-setup/recovery-key",
    confirm: "/sign-in-setup/recovery-key/confirm",
  },
} as const;

type Steps = keyof typeof steps;

/**
 * Shows a new recovery key, which is pending in the session until the user types it back. It is
 * only shown during these steps, and never again once saved.
 */
export function SaveRecoveryKey({
  recoveryKey,
  purpose,
  steps: at,
  cancel,
}: {
  recoveryKey: string;
  purpose: RecoveryKeyPurpose;
  steps: Steps;
  /** Cancels saving the key, an action of the step (see lib/busy.ts). */
  cancel: () => Promise<unknown>;
}) {
  return (
    <StepCard
      title="Save your recovery key"
      standalone={at === "setup"}
      actions={
        <>
          <ActionButton variant="secondary" action={cancel}>
            Cancel
          </ActionButton>
          <Button asChild>
            <Link to={steps[at].confirm}>I have saved it</Link>
          </Button>
        </>
      }
    >
      {purposes[purpose] ? <p>{purposes[purpose]}</p> : null}
      <p
        aria-label="Your recovery key"
        className="rounded-md border bg-muted px-4 py-3 font-mono text-lg leading-loose [word-spacing:0.25em] break-words select-all"
      >
        {recoveryKey}
      </p>
      <div>
        <CopyButton value={recoveryKey} label="recovery key" />
      </div>
      <p>
        Write it down or save it in your password manager, somewhere only you can get to. It is only
        shown here, once. On the next page you type it in, to show that you have it.
      </p>
    </StepCard>
  );
}

/** Asks for the recovery key just shown, to make sure the user saved it. */
export function ConfirmRecoveryKey({
  steps: at,
  onSave,
  error,
}: {
  steps: Steps;
  /** Saves the key, and settles once that is done or has failed. */
  onSave: (recoveryKey: string) => Promise<unknown>;
  error?: string | undefined;
}) {
  const [recoveryKey, setRecoveryKey] = useState("");

  return (
    <StepCard
      title="Type your recovery key"
      standalone={at === "setup"}
      onSave={() => onSave(recoveryKey)}
      actions={
        <>
          <Button variant="secondary" asChild>
            <Link to={steps[at].key}>Show the key again</Link>
          </Button>
          <Button type="submit">Confirm</Button>
        </>
      }
    >
      <p>Type in the recovery key you just saved. Case, spaces and dashes don&apos;t matter.</p>
      <Field label="Recovery key" error={error}>
        {(control) => (
          <Textarea
            {...control}
            name="recoveryKey"
            rows={4}
            required
            autoComplete="off"
            autoCapitalize="characters"
            spellCheck={false}
            value={recoveryKey}
            onChange={(event) => {
              setRecoveryKey(event.target.value);
            }}
            className="field-sizing-fixed font-mono uppercase"
          />
        )}
      </Field>
    </StepCard>
  );
}
