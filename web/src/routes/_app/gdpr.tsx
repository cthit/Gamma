import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute } from "@tanstack/react-router";
import { PeopleChecklist, type ChecklistChange } from "@/components/admin/people-checklist";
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
  const changeGdprTrained = useMutation(GdprTrainingService.method.changeGdprTrained);

  async function save({ userIds, added, removed, revision }: ChecklistChange) {
    const changed = await changeGdprTrained.mutateAsync({
      loadedRevision: revision,
      addedUserIds: added,
      removedUserIds: removed,
    });
    toast.success("Saved who is GDPR trained.");
    const result = await refetch();
    if (result.isSuccess) {
      return result.data;
    }
    const saved = new Set(userIds);
    return {
      users: data.users.map((user) => ({ ...user, checked: saved.has(user.id) })),
      revision: changed.revision,
    };
  }

  return (
    <PeopleChecklist
      title="Gdpr trained"
      column="Gdpr trained"
      users={data.users}
      revision={data.revision}
      save={save}
    />
  );
}
