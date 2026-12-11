import { createFileRoute } from "@tanstack/react-router";
import { loadFresh, redirectIfMoved, useChange } from "@/components/security/data";
import { ConfirmRecoveryKey } from "@/components/security/recovery-key";
import { SignInMethodsService } from "@/gen/gamma/web/v1/security_pb";
import { fieldErrors } from "@/lib/rpc";

export const Route = createFileRoute("/_app/me/security/recovery-key/confirm")({
  loader: async ({ context, ...load }) => {
    redirectIfMoved(
      await loadFresh(
        context.queryClient,
        load,
        SignInMethodsService.method.getRecoveryKeyConfirmation,
        {},
      ),
    );
  },
  component: ConfirmSecurityRecoveryKey,
});

function ConfirmSecurityRecoveryKey() {
  const confirm = useChange(SignInMethodsService.method.confirmRecoveryKey);
  return (
    <ConfirmRecoveryKey
      steps="security"
      onSave={(recoveryKey) => confirm.mutateAsync({ recoveryKey })}
      error={fieldErrors<"recoveryKey">(confirm.error).recoveryKey}
    />
  );
}
