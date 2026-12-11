import { useId, useState } from "react";
import { tellFailure } from "@/lib/failures";
import { describePasskeyError, passkeysSupported, registerPasskey } from "@/lib/passkeys";

/**
 * Adding a passkey to the signed in account, or to the account being set up. Gamma checks the
 * passkey ceremony and whether this session may add one, like before. Once it is added, adding
 * stays done, whatever `onAdded` does next, such as loading the page that tells it: a failure of
 * that is told, but is no failure of adding the passkey, and doesn't offer to add it again.
 */
export function useAddPasskey(onAdded: () => Promise<unknown>) {
  const [label, setLabel] = useState("");
  const [error, setError] = useState<string>();
  const [adding, setAdding] = useState(false);
  const errorId = useId();
  const supported = passkeysSupported();

  async function add() {
    setError(undefined);
    setAdding(true);
    try {
      await registerPasskey(label.trim() || "Passkey");
    } catch (failure) {
      setError(describePasskeyError(failure));
      setAdding(false);
      return;
    }
    try {
      await onAdded();
    } catch (failure) {
      tellFailure(failure);
    }
  }

  return {
    label,
    setLabel,
    add,
    adding,
    supported,
    errorId,
    error: supported ? error : "This browser doesn't support passkeys.",
  };
}

export type PasskeyAdder = ReturnType<typeof useAddPasskey>;
