import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { useState } from "react";
import { loadFresh, redirectIfMoved, useChange } from "@/components/security/data";
import { NewPasswordFields } from "@/components/security/new-password-fields";
import { StepCard } from "@/components/security/step-card";
import { Button } from "@/components/ui/button";
import { SignInMethodsService } from "@/gen/gamma/web/v1/security_pb";

export const Route = createFileRoute("/_app/me/security/passkeys/replace-with-password")({
  loader: async ({ context, ...load }) => {
    redirectIfMoved(
      await loadFresh(
        context.queryClient,
        load,
        SignInMethodsService.method.getReplaceLastPasskey,
        {},
      ),
    );
  },
  component: ReplaceLastPasskey,
});

function ReplaceLastPasskey() {
  const { passkey, cid } = useSuspenseQuery(
    SignInMethodsService.method.getReplaceLastPasskey,
    {},
  ).data;
  const replace = useChange(SignInMethodsService.method.replaceLastPasskey);
  const [passwords, setPasswords] = useState({ newPassword: "", confirmPassword: "" });

  return (
    <StepCard
      title="Remove your only passkey"
      onSave={() =>
        replace.mutateAsync({ credentialId: passkey?.credentialId ?? "", ...passwords })
      }
      actions={
        <>
          <Button variant="secondary" asChild>
            <Link to="/me/security">Cancel</Link>
          </Button>
          <Button variant="destructive" type="submit">
            Remove passkey and use password
          </Button>
        </>
      }
    >
      <p>
        {passkey?.label} is your only passkey. Choose a password to sign in with instead. Signing in
        with it also asks for a code sent to your email, or from an authenticator app if you set one
        up later.
      </p>
      <p>
        This browser won&apos;t be asked for an email code for 30 days. Saving the password removes
        the passkey and signs you out of your existing Gamma sessions.
      </p>
      <div className="flex flex-col gap-4">
        <NewPasswordFields
          cid={cid}
          values={passwords}
          onChange={setPasswords}
          error={replace.error}
          labels={{ newPassword: "New password", confirmPassword: "Confirm new password" }}
        />
      </div>
    </StepCard>
  );
}
