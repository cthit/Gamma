import { ConfirmButton } from "@/components/confirm-button";
import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { useNavigate } from "@tanstack/react-router";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { queryKey, refreshPeople } from "@/components/people/queries";
import { ActionButton } from "@/components/action-button";
import { PrivateEmail } from "@/components/private-fields";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { PeopleService } from "@/gen/gamma/web/v1/people_pb";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { Badge } from "@/components/ui/badge";
import { Contact, Pencil } from "lucide-react";
import { toast } from "@/lib/toast";

/** An account as admins see it, and what they can do with it. */
export function UserDetailsCard({ userId }: { userId: string }) {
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

  async function deleteUser({ leadTo }: ActionContext) {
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
          <CardTitle className="flex items-center gap-2">
            <Contact className="size-5 text-primary-text" aria-hidden />
            User details
          </CardTitle>
          <Badge variant={account.locked ? "destructive" : "default"}>
            {account.locked ? "Locked" : "Active"}
          </Badge>
        </CardHeader>
        <CardContent className="grow">
          <KeyValue className="min-w-0 grow">
            <KeyValueRow name="Name">{account.name}</KeyValueRow>
            <KeyValueRow name="CID">
              <span className="mono">{account.cid}</span>
            </KeyValueRow>
            <KeyValueRow name="Acceptance year">{account.acceptanceYear}</KeyValueRow>
            <KeyValueRow name="Email">
              <PrivateEmail email={account.email} />
            </KeyValueRow>
            <KeyValueRow name="Has GDPR training">{account.gdprTrained ? "Yes" : "No"}</KeyValueRow>
          </KeyValue>
        </CardContent>
        <CardFooter>
          <Button
            variant="secondary"
            onClick={() => void navigate({ to: "/users/$id/edit", params: { id: userId } })}
          >
            <Pencil aria-hidden />
            Edit user
          </Button>
          {account.locked ? (
            <ActionButton variant="secondary" action={() => changeLocked(false)}>
              Unlock user
            </ActionButton>
          ) : account.self ? null : (
            <ConfirmButton
              triggerVariant="secondary"
              title={<>Lock {account.name}?</>}
              description="This signs them out on every device. They cannot sign back in until an admin unlocks the account."
              confirm="Lock user"
              action={() => changeLocked(true)}
            >
              Lock user
            </ConfirmButton>
          )}
          <ConfirmButton
            title={<>Delete {account.name}?</>}
            description="This permanently removes the account. If they own clients, arrange deletion of the data those clients collected first. Gamma cannot erase external applications or backups."
            confirm="Delete user"
            action={deleteUser}
          >
            Delete user
          </ConfirmButton>
        </CardFooter>
      </Card>
    </BusyScope>
  );
}
