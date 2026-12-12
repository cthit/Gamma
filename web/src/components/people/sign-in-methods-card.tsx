import { ShieldCheck } from "lucide-react";
import { useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { useKeepOnPage, useOneTimeCredentials } from "@/components/clients/one-time-credentials";
import { Copyable } from "@/components/people/copyable";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { refreshPeople } from "@/components/people/queries";
import { ConfirmButton } from "@/components/confirm-button";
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
          <CardTitle className="flex items-center gap-2">
            <ShieldCheck aria-hidden className="size-5 text-primary-text" />
            How the user signs in
          </CardTitle>
        </CardHeader>
        <CardContent className="grow">
          {recoveryLink !== undefined ? (
            <>
              <div role="status">
                <Callout tone="success">
                  Credentials and sessions revoked. Give this single-use link only to the verified
                  user. It expires in 15 minutes. Email recovery is off.
                </Callout>
              </div>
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
          {!account.self && account.locked && !reset.error ? (
            <p>Unlock this user before resetting how they sign in.</p>
          ) : null}
        </CardContent>
        {!account.self && !account.locked ? (
          <CardFooter>
            <ConfirmButton
              title={<>Reset sign-in for {account.name}?</>}
              description={
                <>
                  <span className="block font-medium text-foreground">
                    Verify their identity before continuing.
                  </span>
                  <span className="mt-3 block">
                    This signs them out everywhere and removes their password, passkeys,
                    authenticator app and recovery key.
                  </span>
                  <span className="mt-3 block">
                    Anyone with the link can recover this account within 15 minutes. Share it
                    directly through a trusted channel. They won’t need their old inbox.
                  </span>
                  <span className="mt-3 block">
                    Email recovery stays off until they verify an address and turn it on.
                  </span>
                </>
              }
              confirm="Generate recovery link"
              action={resetSignIn}
            >
              Reset sign-in
            </ConfirmButton>
          </CardFooter>
        ) : null}
      </Card>
    </BusyScope>
  );
}
