import { ActionButton } from "@/components/action-button";
import { ConfirmButton } from "@/components/security/confirm-button";
import type { PasskeyAdder } from "@/components/security/use-add-passkey";
import { Input } from "@/components/ui/input";
import { Field, FieldError } from "@/lib/forms";

/** The name of the new passkey, and what went wrong adding it. */
export function PasskeyLabelField({ adder, label }: { adder: PasskeyAdder; label: string }) {
  return (
    <div className="flex flex-col gap-1.5">
      <Field label={label}>
        {(control) => (
          <Input
            {...control}
            type="text"
            maxLength={60}
            placeholder="My phone"
            value={adder.label}
            onChange={(event) => {
              adder.setLabel(event.target.value);
            }}
          />
        )}
      </Field>
      <div role="alert">
        {adder.error ? <FieldError id={adder.errorId}>{adder.error}</FieldError> : null}
      </div>
    </div>
  );
}

/**
 * Starts the passkey prompt. When the passkey replaces the user's password, it asks first, with
 * `replaces` saying what goes.
 */
export function AddPasskeyButton({
  adder,
  replaces,
}: {
  adder: PasskeyAdder;
  replaces?: string | undefined;
}) {
  const disabled = !adder.supported || adder.adding;
  const describedBy = adder.error ? adder.errorId : undefined;
  if (replaces) {
    return (
      <ConfirmButton
        variant="default"
        title="Add a passkey"
        description={`${replaces} will be removed and you will sign in with passkeys only.`}
        confirm="Continue and add passkey"
        disabled={disabled}
        action={adder.add}
      >
        Add a passkey
      </ConfirmButton>
    );
  }
  return (
    <ActionButton disabled={disabled} aria-describedby={describedBy} action={adder.add}>
      Add a passkey
    </ActionButton>
  );
}
