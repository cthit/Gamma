import { createFileRoute } from "@tanstack/react-router";
import { useId, useState } from "react";
import { CopyButton } from "@/components/security/copy-button";
import {
  loadSecretStep,
  redirectIfMoved,
  useChange,
  useSecretStep,
} from "@/components/security/data";
import { QrCode } from "@/components/security/qr-code";
import { StepCard } from "@/components/security/step-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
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
  // Gamma forgets the pending key, and the page goes back to the security page.
  const cancel = useChange(SignInMethodsService.method.cancelTotpSetup);
  const [code, setCode] = useState("");
  const secretLabelId = useId();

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
      <div className="flex flex-col gap-5 sm:flex-row sm:items-center">
        {setup.qrCode ? (
          <div className="w-full max-w-48 shrink-0">
            <QrCode code={setup.qrCode} label="QR code for setting up your authenticator app" />
          </div>
        ) : null}
        <div className="flex min-w-0 flex-col gap-1.5">
          <span id={secretLabelId} className="text-sm font-medium">
            Key to enter in the app
          </span>
          <div className="flex flex-wrap items-center gap-2">
            <code
              aria-labelledby={secretLabelId}
              className="rounded-md border bg-muted px-2.5 py-1.5 text-sm break-all select-all"
            >
              {setup.secret}
            </code>
            <CopyButton value={setup.secret} label="authenticator app key" />
          </div>
        </div>
      </div>
      <Field label="Code from the app" error={fieldErrors<"code">(confirm.error).code}>
        {(control) => (
          <Input
            {...control}
            name="code"
            type="text"
            inputMode="numeric"
            autoComplete="one-time-code"
            pattern="[0-9 ]*"
            maxLength={7}
            required
            value={code}
            onChange={(event) => {
              setCode(event.target.value);
            }}
            className="h-11 max-w-40 font-mono text-lg tracking-[0.2em] sm:text-lg"
          />
        )}
      </Field>
    </StepCard>
  );
}
