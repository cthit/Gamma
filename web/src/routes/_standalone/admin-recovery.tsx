import { createFileRoute } from "@tanstack/react-router";
import { AdminRecoveryLinkBad } from "@/components/signin/messages";
import { StepHeading } from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { rawSearch, useSearchParam } from "@/components/signin/search";
import { loadSecretStep, useSecretStep } from "@/components/security/data";
import { Button } from "@/components/ui/button";
import { AdminRecoveryService } from "@/gen/gamma/web/v1/signin_pb";
import { NativeForm } from "@/lib/forms";
import { secretRoute } from "@/lib/secret-route";

/**
 * A single-use recovery link that an admin gave after verifying who the user is. Using it is
 * posted to Gamma, which starts setting up a new way to sign in.
 */
export const Route = createFileRoute("/_standalone/admin-recovery")({
  ...secretRoute,
  loader: async ({ context, ...load }) => {
    await loadSecretStep(context.queryClient, load, AdminRecoveryService.method.getAdminRecovery, {
      token: rawSearch(load.location).get("token") ?? "",
    });
  },
  component: AdminRecovery,
});

function AdminRecovery() {
  const token = useSearchParam("token");
  const { valid } = useSecretStep(AdminRecoveryService.method.getAdminRecovery, { token });
  if (!valid) {
    return <AdminRecoveryLinkBad />;
  }
  return (
    <SignInCard>
      <StepHeading>Recover your account</StepHeading>
      <p>
        An admin gave you this single-use link after verifying your identity. Continue to set up a
        new passkey or password.
      </p>
      <p>
        Email recovery stays off. Once you can sign in, verify a current email address from your
        profile before turning email recovery on.
      </p>
      <p>
        You will also save a recovery key, so you can get back in without access to your old email.
      </p>
      <NativeForm action="/admin-recovery">
        <input type="hidden" name="token" value={token} />
        <Button type="submit" className="w-full">
          Set up new sign-in credentials
        </Button>
      </NativeForm>
    </SignInCard>
  );
}
