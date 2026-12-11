import { createFileRoute } from "@tanstack/react-router";
import { UserAgreementPage } from "@/components/signin/user-agreement";

/** The user agreement, which is also Gamma's privacy policy. */
export const Route = createFileRoute("/privacy")({
  component: UserAgreementPage,
});
