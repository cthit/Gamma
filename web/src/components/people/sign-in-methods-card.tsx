import { useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { ActionButton } from "@/components/action-button";
import { useKeepOnPage, useOneTimeCredentials } from "@/components/clients/one-time-credentials";
import { Copyable } from "@/components/people/copyable";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { refreshPeople } from "@/components/people/queries";
import { Callout } from "@/components/sign-in-card";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { PeopleService } from "@/gen/gamma/web/v1/people_pb";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { everyFailureShownInPlace } from "@/lib/failures";
import { errorMessage } from "@/lib/rpc";
import { useSecretMutation } from "@/lib/secret-mutation";
import { shownPage } from "@/lib/toast";

const yesNo = (value: boolean) => (value ? "Yes" : "No");

/**
 * How a user signs in, and recovering their account for them: their credentials and sessions are
 * revoked, and the admin hands them a single-use recovery link. Key it on the user, so that the
 * link is never shown on another user's page.
 */
export function SignInMethodsCard({ userId }: { userId: string }) {
  const account = useSuspenseQuery(PeopleService.method.getUserAccount, { id: userId }).data;
  const methods = account.signInMethods;
  const queryClient = useQueryClient();

  // The recovery link is a secret, shown once: only the card holds it, and forgets it once it is
  // gone (see the key in users/$id).
  const reset = useSecretMutation(PeopleService.method.resetSignIn, {
    // Shown on the card while it is on the page; told in a message once the admin has left it.
    meta: everyFailureShownInPlace,
  });
  const [recoveryLink, setRecoveryLink] = useOneTimeCredentials<string>(`recovery-${userId}`);
  // The old credentials are revoked as the reset is made: the admin stays until the link is shown.
  const { keep, deliver } = useKeepOnPage();

  async function resetSignIn({ shown }: ActionContext) {
    if (
      !window.confirm("Revoke this user's credentials and sessions and generate a recovery link?")
    ) {
      return;
    }
    const page = shownPage();
    const { recoveryLink: link } = await keep(reset, { id: userId });
    deliver(shown(), setRecoveryLink, {
      key: `recovery-${userId}`,
      path: page,
      value: link,
      what: "recovery link",
    });
    await refreshPeople(queryClient);
  }

  return (
    <BusyScope>
      <Card>
        <CardHeader>
          <CardTitle>How the user signs in</CardTitle>
        </CardHeader>
        <CardContent>
          {recoveryLink !== undefined ? (
            <>
              <div role="status">
                <Callout tone="success">
                  The user's old credentials and sessions were revoked. Email recovery is off. Give
                  the recovery link directly to the person whose identity you verified.
                </Callout>
              </div>
              <p>
                Single-use recovery link, valid for 15 minutes. Anyone with this link can recover
                this account.
              </p>
              <Copyable value={recoveryLink} label="recovery link" />
            </>
          ) : null}
          {reset.error ? (
            <div role="alert">
              <Callout tone="danger">{errorMessage(reset.error)}</Callout>
            </div>
          ) : null}
          <KeyValue>
            <KeyValueRow name="Password">{yesNo(methods?.hasPassword ?? false)}</KeyValueRow>
            <KeyValueRow name="Passkeys">{methods?.passkeys ?? 0}</KeyValueRow>
            <KeyValueRow name="Authenticator app">
              {yesNo(methods?.authenticatorApp ?? false)}
            </KeyValueRow>
            <KeyValueRow name="Recovery key">{yesNo(methods?.recoveryKey ?? false)}</KeyValueRow>
            <KeyValueRow name="Email recovery">
              {methods?.admin
                ? "No, admins can never recover by email"
                : yesNo(methods?.emailRecovery ?? false)}
            </KeyValueRow>
          </KeyValue>
          <p className="text-meta text-muted-foreground">
            Verify the person's identity before recovering their account. This removes their
            password, passkeys, authenticator app and recovery key, revokes their sessions, and
            creates a single-use recovery link. Give the link directly to them through a trusted
            channel. They do not need access to their old email. Email recovery stays off until they
            verify a current address.
          </p>
          {!account.self && account.locked && !reset.error ? (
            <p>Unlock this user before resetting how they sign in.</p>
          ) : null}
        </CardContent>
        {!account.self && !account.locked ? (
          <CardFooter>
            <ActionButton
              variant="destructive"
              action={resetSignIn}
              className="h-auto min-h-10 shrink py-2 text-center whitespace-normal"
            >
              Reset sign-in and generate recovery link
            </ActionButton>
          </CardFooter>
        ) : null}
      </Card>
    </BusyScope>
  );
}
