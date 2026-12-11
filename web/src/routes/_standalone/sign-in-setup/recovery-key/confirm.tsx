import { createFileRoute } from "@tanstack/react-router";
import { loadFresh, redirectIfMoved, useChange } from "@/components/security/data";
import { ConfirmRecoveryKey } from "@/components/security/recovery-key";
import { SignInSetupService } from "@/gen/gamma/web/v1/security_pb";
import { fieldErrors } from "@/lib/rpc";

export const Route = createFileRoute("/_standalone/sign-in-setup/recovery-key/confirm")({
  loader: async ({ context, ...load }) => {
    redirectIfMoved(
      await loadFresh(
        context.queryClient,
        load,
        SignInSetupService.method.getSignInSetupRecoveryKeyConfirmation,
        {},
      ),
    );
  },
  component: ConfirmSetupRecoveryKey,
});

function ConfirmSetupRecoveryKey() {
  const confirm = useChange(SignInSetupService.method.confirmSignInSetupRecoveryKey);
  return (
    <ConfirmRecoveryKey
      steps="setup"
      onSave={(recoveryKey) => confirm.mutateAsync({ recoveryKey })}
      error={fieldErrors<"recoveryKey">(confirm.error).recoveryKey}
    />
  );
}
