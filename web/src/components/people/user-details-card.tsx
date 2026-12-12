import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "@tanstack/react-router";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { queryKey, refreshPeople } from "@/components/people/queries";
import { ActionButton } from "@/components/action-button";
import { PrivateEmail } from "@/components/private-email";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { PeopleService } from "@/gen/gamma/web/v1/people_pb";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { userAvatarUrl } from "@/lib/images";
import { toast } from "@/lib/toast";

/** An account as admins see it, and what they can do with it. */
export function UserDetailsCard({
  userId,
  avatarVersion,
}: {
  userId: string;
  avatarVersion: string;
}) {
  const account = useSuspenseQuery(PeopleService.method.getUserAccount, { id: userId }).data;
  const queryClient = useQueryClient();
  const navigate = useNavigate();

  const setLocked = useMutation(PeopleService.method.setUserLocked);
  const remove = useMutation(PeopleService.method.deleteUser);

  async function changeLocked(locked: boolean) {
    await setLocked.mutateAsync({ id: userId, locked });
    await refreshPeople(queryClient);
    toast.success(locked ? "User locked" : "User unlocked");
  }

  async function lock() {
    if (
      window.confirm(
        `Are you sure you wish to lock ${account.name}? They will be signed out and will not be able to sign in until the account is unlocked.`,
      )
    ) {
      await changeLocked(true);
    }
  }

  async function deleteUser({ leadTo }: ActionContext) {
    if (
      !window.confirm(
        `Are you sure you wish to delete ${account.name}? If they own clients, first arrange deletion of the user data those clients collected. Gamma cannot erase their external applications or backups.`,
      )
    ) {
      return;
    }
    await remove.mutateAsync({ id: userId });
    // The people page loads everyone again, without the deleted user, before it shows.
    queryClient.removeQueries({ queryKey: queryKey(PeopleService.method.listPeople) });
    await leadTo(() => navigate({ to: "/users" }));
    queryClient.removeQueries({
      queryKey: queryKey(PeopleService.method.getPerson, { id: userId }),
    });
    queryClient.removeQueries({
      queryKey: queryKey(PeopleService.method.getUserAccount, { id: userId }),
    });
    await refreshPeople(queryClient);
  }

  return (
    // Locking, unlocking and deleting are done one at a time, until what follows them is done.
    <BusyScope>
      <Card>
        <CardHeader>
          <CardTitle>User details</CardTitle>
        </CardHeader>
        <CardContent className="sm:flex-row sm:items-start sm:gap-6">
          <img
            src={userAvatarUrl(userId, avatarVersion)}
            alt="User avatar"
            width={80}
            height={80}
            className="size-20 shrink-0 rounded-full border bg-muted object-cover"
          />
          <KeyValue className="min-w-0 grow">
            <KeyValueRow name="Name">{account.name}</KeyValueRow>
            <KeyValueRow name="Cid">
              <span className="mono">{account.cid}</span>
            </KeyValueRow>
            <KeyValueRow name="Acceptance year">{account.acceptanceYear}</KeyValueRow>
            <KeyValueRow name="Email">
              <PrivateEmail email={account.email} />
            </KeyValueRow>
            <KeyValueRow name="Has GDPR training">{String(account.gdprTrained)}</KeyValueRow>
            <KeyValueRow name="Is locked">{String(account.locked)}</KeyValueRow>
          </KeyValue>
        </CardContent>
        <CardFooter>
          <Button
            variant="secondary"
            onClick={() => void navigate({ to: "/users/$id/edit", params: { id: userId } })}
          >
            Edit user
          </Button>
          {account.locked ? (
            <ActionButton variant="secondary" action={() => changeLocked(false)}>
              Unlock user
            </ActionButton>
          ) : account.self ? null : (
            <ActionButton variant="destructive" action={lock}>
              Lock user
            </ActionButton>
          )}
          <ActionButton variant="destructive" action={deleteUser}>
            Delete user
          </ActionButton>
        </CardFooter>
      </Card>
    </BusyScope>
  );
}
