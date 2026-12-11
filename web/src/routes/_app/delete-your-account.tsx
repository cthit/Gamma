import { AccountDeletionService } from "@/gen/gamma/web/v1/me_pb";
import { createFileRoute } from "@tanstack/react-router";
import { DeleteYourAccount } from "@/components/me/delete-your-account";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/delete-your-account")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, AccountDeletionService.method.getAccountDeletion, {}),
  component: DeleteYourAccount,
});
