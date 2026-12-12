import { Link } from "@tanstack/react-router";
import { useState } from "react";
import { PrivateCode, RecoveryKeyInput } from "@/components/private-fields";
import { StepCard } from "@/components/security/step-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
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

export function SaveRecoveryKey({
  recoveryKey,
  purpose,
  steps: at,
  cancel,
}: {
  recoveryKey: string;
  purpose: RecoveryKeyPurpose;
  steps: Steps;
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
      <PrivateCode value={recoveryKey} label="recovery key" />
      <p>
        Copy it into your password manager or write it down somewhere private. You’ll enter it on
        the next page to confirm you saved it.
      </p>
    </StepCard>
  );
}

export function ConfirmRecoveryKey({
  steps: at,
  onSave,
  error,
}: {
  steps: Steps;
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
          <RecoveryKeyInput
            {...control}
            value={recoveryKey}
            onChange={(event) => {
              setRecoveryKey(event.target.value);
            }}
          />
        )}
      </Field>
    </StepCard>
  );
}
