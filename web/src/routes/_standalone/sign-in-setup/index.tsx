import { createConnectQueryKey, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { useState } from "react";
import { loadFresh, useChange } from "@/components/security/data";
import { NewPasswordFields } from "@/components/security/new-password-fields";
import { AddPasskeyButton, PasskeyLabelField } from "@/components/security/passkeys";
import { useAddPasskey } from "@/components/security/use-add-passkey";
import { SignInCard } from "@/components/sign-in-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { RpcForm } from "@/lib/rpc-form";
import {
  SignInSetupReason,
  SignInSetupService,
  type GetSignInSetupResponse,
} from "@/gen/gamma/web/v1/security_pb";

export const Route = createFileRoute("/_standalone/sign-in-setup/")({
  loader: ({ context, ...load }) =>
    loadFresh(context.queryClient, load, SignInSetupService.method.getSignInSetup, {}),
  component: SignInSetup,
});

const reasons: Record<SignInSetupReason, string> = {
  [SignInSetupReason.UNSPECIFIED]: "",
  [SignInSetupReason.NEW_ACCOUNT]: "Your account has been created. Now choose how you sign in.",
  [SignInSetupReason.EMAIL]: "Choose a new way to sign in.",
  [SignInSetupReason.ADMIN_RECOVERY]:
    "An admin helped you recover this account. Save a new recovery key, then choose a new way to sign in. Email recovery stays off until you verify a current email address from your profile after signing in.",
  [SignInSetupReason.RECOVERY_KEY]:
    "Your passkeys, password and authenticator app were removed, and you were signed out everywhere. Choose a new way to sign in. Your recovery key keeps working until you have, or until you save a new one.",
};

function SignInSetup() {
  const setup = useSuspenseQuery(SignInSetupService.method.getSignInSetup, {}).data;
  const cancel = useChange(SignInSetupService.method.cancelSignInSetup);

  return (
    <SignInCard
      wide
      footer={
        <div>
          <ActionButton variant="secondary" size="sm" action={() => cancel.mutateAsync({})}>
            Cancel and sign out
          </ActionButton>
        </div>
      }
    >
      {setup.done ? <Done setup={setup} /> : <Choose setup={setup} />}
    </SignInCard>
  );
}

interface Setup {
  setup: GetSignInSetupResponse;
}

function Choose({ setup }: Setup) {
  return (
    <section className="flex flex-col gap-4">
      <h2 className="text-heading">Set up how you sign in, {setup.nick}</h2>
      {reasons[setup.reason] ? <p>{reasons[setup.reason]}</p> : null}
      {setup.needsRecoveryKey ? <RecoveryKeyFirst /> : <Methods setup={setup} />}
    </section>
  );
}

function RecoveryKeyFirst() {
  const create = useChange(SignInSetupService.method.createSignInSetupRecoveryKey);
  return (
    <>
      <h3 className="mt-1 text-body font-semibold">First, save a new recovery key</h3>
      <p>
        Email recovery is off for your account, so you need a recovery key to get back in with. Save
        it before you choose how you sign in.
      </p>
      <div>
        <ActionButton action={() => create.mutateAsync({})}>Create a recovery key</ActionButton>
      </div>
    </>
  );
}

function Methods({ setup }: Setup) {
  const queryClient = useQueryClient();
  // Shows what the setup has become, such as being done.
  const reload = () =>
    queryClient.invalidateQueries({
      queryKey: createConnectQueryKey({
        schema: SignInSetupService.method.getSignInSetup,
        cardinality: undefined,
      }),
    });
  const adder = useAddPasskey(reload);
  const setPassword = useChange(SignInSetupService.method.setSignInSetupPassword);
  const [passwords, setPasswords] = useState({ newPassword: "", confirmPassword: "" });

  async function submit() {
    try {
      await setPassword.mutateAsync(passwords);
    } catch (error) {
      // Shows what the setup has become, such as being done, also once this form is gone.
      void reload();
      throw error;
    }
  }

  return (
    <>
      {setup.canAddPasskey ? (
        <>
          <h3 className="mt-1 text-body font-semibold">Passkey (recommended)</h3>
          <p>
            Sign in with your phone, a security key or your computer&apos;s fingerprint reader or
            PIN, without a password.
          </p>
          {setup.hasPassword ? (
            <p>
              <strong>Adding a passkey removes your current password.</strong>
            </p>
          ) : null}
          <PasskeyLabelField adder={adder} label="Name of the passkey" />
          <div>
            <AddPasskeyButton adder={adder} />
          </div>
        </>
      ) : null}

      <h3 className="mt-1 text-body font-semibold">
        {setup.canAddPasskey ? "Or a password" : "Password"}
      </h3>
      <RpcForm onSave={submit} className="flex flex-col gap-4">
        <NewPasswordFields
          cid={setup.cid}
          values={passwords}
          onChange={setPasswords}
          error={setPassword.error}
          labels={{ newPassword: "Password", confirmPassword: "Confirm password" }}
        />
        <div>
          <Button type="submit" variant="secondary">
            Use a password
          </Button>
        </div>
      </RpcForm>
    </>
  );
}

function Done({ setup }: Setup) {
  const finish = useChange(SignInSetupService.method.finishSignInSetup);
  return (
    <>
      {setup.reason === SignInSetupReason.ADMIN_RECOVERY ? (
        <section className="flex flex-col gap-4">
          <h2 className="text-heading">Check your email address</h2>
          <p>
            After signing in, choose Change email on your profile to verify an address you can
            access. You can confirm your current address or enter a new one if your old student
            email no longer works.
            {setup.hasPassword
              ? " Sign in on this browser first: signing in with your password elsewhere asks for a code sent to your email."
              : ""}
          </p>
          <p>Email recovery stays off until you verify an address and choose to turn it on.</p>
        </section>
      ) : null}
      <section className="flex flex-col gap-4">
        <h2 className="text-heading">You&apos;re all set</h2>
        <p>Sign in with what you just set up.</p>
        <div>
          <ActionButton action={() => finish.mutateAsync({})}>Continue to signing in</ActionButton>
        </div>
      </section>
    </>
  );
}
