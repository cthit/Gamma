import { createQueryOptions, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute } from "@tanstack/react-router";
import { PeopleChecklist, type ChecklistChange } from "@/components/admin/people-checklist";
import { AdminService } from "@/gen/gamma/web/v1/admin_pb";
import { transport } from "@/lib/rpc";
import { sessionQueryKey } from "@/lib/session";
import { toast } from "@/lib/toast";
import { fetchFreshQuery } from "@/lib/query";

const adminsQuery = createQueryOptions(AdminService.method.listAdmins, {}, { transport });

export const Route = createFileRoute("/_app/admins")({
  loader: {
    handler: ({ context, ...load }) =>
      fetchFreshQuery(context.queryClient, load, AdminService.method.listAdmins, {}),
    staleReloadMode: "blocking",
  },
  preload: false,
  component: Admins,
});

function Admins() {
  const queryClient = useQueryClient();
  const { data, refetch } = useSuspenseQuery(AdminService.method.listAdmins, {});
  const setAdmins = useMutation(AdminService.method.setAdmins);

  async function save({ userIds, loadedUserIds }: ChecklistChange) {
    await setAdmins.mutateAsync({ userIds, loadedUserIds });
    toast.success("Saved who is an admin.");
    void queryClient.invalidateQueries({ queryKey: sessionQueryKey });
    const result = await refetch();
    if (result.isError) {
      await queryClient.resetQueries({ queryKey: adminsQuery.queryKey });
      return undefined;
    }
    return result.data;
  }

  return <PeopleChecklist title="Admins" column="Admin" users={data.users} save={save} />;
}
