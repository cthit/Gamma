import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute } from "@tanstack/react-router";
import { PeopleChecklist } from "@/components/admin/people-checklist";
import { GdprTrainingService } from "@/gen/gamma/web/v1/admin_pb";
import { toast } from "@/lib/toast";
import { fetchFreshQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/gdpr")({
  // Loaded anew whenever the page opens: the form saves who is GDPR trained from what it shows.
  loader: {
    handler: ({ context, ...load }) =>
      fetchFreshQuery(context.queryClient, load, GdprTrainingService.method.listGdprTrained, {}),
    // A page opened after it was shown before waits for the new load, instead of showing the list
    // it showed then and loading it again behind it.
    staleReloadMode: "blocking",
  },
  // Never loaded in advance: a page opened while its preload loads would show the preload's list,
  // which may be older than a change saved meanwhile (see fetchFreshQuery).
  preload: false,
  component: Gdpr,
});

function Gdpr() {
  const { data, refetch } = useSuspenseQuery(GdprTrainingService.method.listGdprTrained, {});
  const setGdprTrained = useMutation(GdprTrainingService.method.setGdprTrained);

  async function save(userIds: string[], loadedUserIds: string[]) {
    // A failure is told by the MutationCache, with Reload for a change made meanwhile.
    await setGdprTrained.mutateAsync({ userIds, loadedUserIds });
    toast.success("Saved who is GDPR trained.");
    const result = await refetch();
    if (result.isSuccess) {
      return result.data.users;
    }
    // The list could not be loaded again, and still holds who was trained before the save. The boxes
    // show what was saved, which the next save changes from.
    const saved = new Set(userIds);
    return data.users.map((user) => ({ ...user, checked: saved.has(user.id) }));
  }

  return (
    <PeopleChecklist title="Gdpr trained" column="Gdpr trained" users={data.users} save={save} />
  );
}
