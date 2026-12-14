import { useId, useState } from "react";
import { tellFailure } from "@/lib/failures";
import { describePasskeyError, passkeysSupported, registerPasskey } from "@/lib/passkeys";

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
