import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute } from "@tanstack/react-router";
import { PeopleChecklist } from "@/components/admin/people-checklist";
import { GdprTrainingService } from "@/gen/gamma/web/v1/admin_pb";
import { toast } from "@/lib/toast";
import { fetchFreshQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/gdpr")({
  loader: {
    handler: ({ context, ...load }) =>
      fetchFreshQuery(context.queryClient, load, GdprTrainingService.method.listGdprTrained, {}),
    staleReloadMode: "blocking",
  },
  preload: false,
  component: Gdpr,
});

function Gdpr() {
  const { data, refetch } = useSuspenseQuery(GdprTrainingService.method.listGdprTrained, {});
  const setGdprTrained = useMutation(GdprTrainingService.method.setGdprTrained);

  async function save(userIds: string[], loadedUserIds: string[]) {
    await setGdprTrained.mutateAsync({ userIds, loadedUserIds });
    toast.success("Saved who is GDPR trained.");
    const result = await refetch();
    if (result.isSuccess) {
      return result.data.users;
    }
    const saved = new Set(userIds);
    return data.users.map((user) => ({ ...user, checked: saved.has(user.id) }));
  }

  return (
    <PeopleChecklist title="Gdpr trained" column="Gdpr trained" users={data.users} save={save} />
  );
}
