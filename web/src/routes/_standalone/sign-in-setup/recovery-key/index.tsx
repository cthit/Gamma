import { createFileRoute } from "@tanstack/react-router";
import {
  loadSecretStep,
  redirectIfMoved,
  useChange,
  useSecretStep,
} from "@/components/security/data";
import { SaveRecoveryKey } from "@/components/security/recovery-key";
import { RecoveryKeyPurpose, SignInSetupService } from "@/gen/gamma/web/v1/security_pb";
import { secretRoute } from "@/lib/secret-route";

export const Route = createFileRoute("/_standalone/sign-in-setup/recovery-key/")({
  ...secretRoute,
  loader: async ({ context, ...load }) => {
    redirectIfMoved(
      await loadSecretStep(
        context.queryClient,
        load,
        SignInSetupService.method.getSignInSetupRecoveryKey,
        {},
      ),
    );
  },
  component: SetupRecoveryKey,
});

function SetupRecoveryKey() {
  const { recoveryKey } = useSecretStep(SignInSetupService.method.getSignInSetupRecoveryKey, {});
  const cancel = useChange(SignInSetupService.method.cancelSignInSetupRecoveryKey);
  return (
    <SaveRecoveryKey
      steps="setup"
      recoveryKey={recoveryKey}
      purpose={RecoveryKeyPurpose.SIGN_IN_SETUP}
      cancel={() => cancel.mutateAsync({})}
    />
  );
}
