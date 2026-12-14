import { createFileRoute } from "@tanstack/react-router";
import { PasswordResetLinkBad } from "@/components/signin/messages";

export const Route = createFileRoute("/_standalone/forgot-password/finalize/passkey")({
  component: PasswordResetLinkBad,
});
