import { createQueryOptions, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { PeopleChecklist } from "@/components/admin/people-checklist";
import { AdminService } from "@/gen/gamma/web/v1/admin_pb";
import { transport } from "@/lib/rpc";
import { sessionQueryKey } from "@/lib/session";
import { toast } from "@/lib/toast";
import { fetchFreshQuery } from "@/lib/query";

const adminsQuery = createQueryOptions(AdminService.method.listAdmins, {}, { transport });

export const Route = createFileRoute("/_app/admins")({
  // Loaded anew whenever the page opens: the form saves who is an admin from what it shows.
  loader: {
    handler: ({ context, ...load }) =>
      fetchFreshQuery(context.queryClient, load, AdminService.method.listAdmins, {}),
    // A page opened after it was shown before waits for the new load, instead of showing the list
    // it showed then and loading it again behind it.
    staleReloadMode: "blocking",
  },
  // Never loaded in advance: a page opened while its preload loads would show the preload's list,
  // which may be older than a change saved meanwhile (see fetchFreshQuery).
  preload: false,
  component: Admins,
});

function Admins() {
  const queryClient = useQueryClient();
  const { data, refetch } = useSuspenseQuery(AdminService.method.listAdmins, {});
  const setAdmins = useMutation(AdminService.method.setAdmins);

  async function save(userIds: string[], loadedUserIds: string[]) {
    // A failure is told by the MutationCache, with Reload for a change made meanwhile.
    await setAdmins.mutateAsync({ userIds, loadedUserIds });
    toast.success("Saved who is an admin.");
    // You may have made yourself no longer an admin.
    void queryClient.invalidateQueries({ queryKey: sessionQueryKey });
    const result = await refetch();
    if (result.isError) {
      // Shows that the page is no longer for you.
      await queryClient.resetQueries({ queryKey: adminsQuery.queryKey });
      return undefined;
    }
    return result.data?.users;
  }

  return <PeopleChecklist title="Admins" column="Admin" users={data.users} save={save} />;
}
