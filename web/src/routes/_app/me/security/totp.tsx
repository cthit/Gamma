import { createFileRoute } from "@tanstack/react-router";
import { useState } from "react";
import { AuthenticatorQrCode, OneTimeCodeInput, PrivateCode } from "@/components/private-fields";
import {
  loadSecretStep,
  redirectIfMoved,
  useChange,
  useSecretStep,
} from "@/components/security/data";
import { StepCard } from "@/components/security/step-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { SignInMethodsService } from "@/gen/gamma/web/v1/security_pb";
import { Field } from "@/lib/forms";
import { fieldErrors } from "@/lib/rpc";
import { secretRoute } from "@/lib/secret-route";

export const Route = createFileRoute("/_app/me/security/totp")({
  ...secretRoute,
  loader: async ({ context, ...load }) => {
    redirectIfMoved(
      await loadSecretStep(context.queryClient, load, SignInMethodsService.method.getTotpSetup, {}),
    );
  },
  component: TotpSetup,
});

function TotpSetup() {
  const setup = useSecretStep(SignInMethodsService.method.getTotpSetup, {});
  const confirm = useChange(SignInMethodsService.method.confirmTotp);
  const cancel = useChange(SignInMethodsService.method.cancelTotpSetup);
  const [code, setCode] = useState("");

  return (
    <StepCard
      title="Set up an authenticator app"
      onSave={() => confirm.mutateAsync({ code })}
      actions={
        <>
          <ActionButton variant="secondary" action={() => cancel.mutateAsync({})}>
            Cancel
          </ActionButton>
          <Button type="submit">Turn on</Button>
        </>
      }
    >
      <ol className="list-decimal space-y-1 pl-5 marker:text-muted-foreground">
        <li>Open your authenticator app and add a new account.</li>
        <li>Scan the QR code, or enter the key below if you can&apos;t scan it.</li>
        <li>Enter the six digit code that the app shows.</li>
      </ol>
      {setup.qrCode && <AuthenticatorQrCode code={setup.qrCode} />}
      <div className="space-y-1">
        <p className="text-sm font-medium">Key to enter in the app</p>
        <PrivateCode value={setup.secret} label="authenticator app key" />
      </div>
      <Field label="Code from the app" error={fieldErrors<"code">(confirm.error).code}>
        {(control) => (
          <OneTimeCodeInput
            {...control}
            value={code}
            onChange={(event) => {
              setCode(event.target.value);
            }}
          />
        )}
      </Field>
    </StepCard>
  );
}
