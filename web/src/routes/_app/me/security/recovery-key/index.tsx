import { createFileRoute } from "@tanstack/react-router";
import {
  loadSecretStep,
  redirectIfMoved,
  useChange,
  useSecretStep,
} from "@/components/security/data";
import { SaveRecoveryKey } from "@/components/security/recovery-key";
import { SignInMethodsService } from "@/gen/gamma/web/v1/security_pb";
import { secretRoute } from "@/lib/secret-route";

export const Route = createFileRoute("/_app/me/security/recovery-key/")({
  ...secretRoute,
  loader: async ({ context, ...load }) => {
    redirectIfMoved(
      await loadSecretStep(
        context.queryClient,
        load,
        SignInMethodsService.method.getRecoveryKey,
        {},
      ),
    );
  },
  component: RecoveryKey,
});

function RecoveryKey() {
  const { recoveryKey, purpose } = useSecretStep(SignInMethodsService.method.getRecoveryKey, {});
  const cancel = useChange(SignInMethodsService.method.cancelRecoveryKey);
  return (
    <SaveRecoveryKey
      steps="security"
      recoveryKey={recoveryKey}
      purpose={purpose}
      cancel={() => cancel.mutateAsync({})}
    />
  );
}
