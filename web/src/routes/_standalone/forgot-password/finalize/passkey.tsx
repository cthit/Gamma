import { createFileRoute } from "@tanstack/react-router";
import { PasswordResetLinkBad } from "@/components/signin/messages";

/**
 * Setting up a passkey with a reset link is posted here. Gamma sends the browser on to the setup
 * when the link works, and shows this page when it doesn't.
 */
export const Route = createFileRoute("/_standalone/forgot-password/finalize/passkey")({
  component: PasswordResetLinkBad,
});
