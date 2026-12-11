import { createFileRoute } from "@tanstack/react-router";
import { UserAgreementPage } from "@/components/signin/user-agreement";

export const Route = createFileRoute("/user-agreement")({
  component: UserAgreementPage,
});
