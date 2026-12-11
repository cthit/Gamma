import { useSuspenseQuery } from "@connectrpc/connect-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { ShieldUser } from "lucide-react";
import { Page } from "@/components/page";
import { SettingsSection, SettingsSections } from "@/components/section";
import { ConfirmButton } from "@/components/security/confirm-button";
import { loadFresh, useChange } from "@/components/security/data";
import { AddPasskeyButton, PasskeyLabelField } from "@/components/security/passkeys";
import { useAddPasskey } from "@/components/security/use-add-passkey";
import { Callout } from "@/components/sign-in-card";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { Badge } from "@/components/ui/badge";
import { CardContent, CardFooter } from "@/components/ui/card";
import {
  Table,
  TableBody,
  TableCell,
  TableHead,
  TableHeader,
  TableRow,
} from "@/components/ui/table";
import {
  SignInMethodsService,
  type GetSignInMethodsResponse,
  type Passkey,
} from "@/gen/gamma/web/v1/security_pb";
import { BusyScope } from "@/lib/busy-scope";
import { loadNextPage } from "@/lib/rpc";

/** Messages that the steps of this page come back with, as ?done=... and ?error=... */
const doneMessages: Record<string, string> = {
  "passkey-added": "The passkey was added. You sign in with passkeys only.",
  "passkey-removed": "The passkey was removed.",
  "password-removed": "Your password was removed. You sign in with a passkey.",
  "totp-enabled": "Your authenticator app is set up.",
  "totp-disabled": "Your authenticator app was removed.",
  "recovery-key-replaced": "Your new recovery key was saved.",
  "email-recovery-disabled":
    "Email recovery is off. Keep your recovery key safe, it is how you get back in.",
  "email-recovery-enabled": "Email recovery is on.",
};

const errorMessages: Record<string, string> = {
  "no-passkey": "Add a passkey before removing your password.",
  "totp-unavailable":
    "An authenticator app is only used together with a password and not by admins, so it wasn't set up.",
  "recovery-key-unavailable": "Admins sign in with passkeys only and don't use a recovery key.",
  "recovery-email-unverified":
    "Verify a current email address from your profile before turning email recovery on.",
};

export const Route = createFileRoute("/_app/me/security/")({
  validateSearch: (
    search: Record<string, unknown>,
  ): { done?: string | undefined; error?: string | undefined } => ({
    done: typeof search["done"] === "string" ? search["done"] : undefined,
    error: typeof search["error"] === "string" ? search["error"] : undefined,
  }),
  loader: ({ context, ...load }) =>
    loadFresh(context.queryClient, load, SignInMethodsService.method.getSignInMethods, {}),
  component: Security,
});

function Security() {
  const { done, error } = Route.useSearch();
  const methods = useSuspenseQuery(SignInMethodsService.method.getSignInMethods, {}).data;
  const doneMessage = done ? doneMessages[done] : undefined;
  const errorMessage = error ? errorMessages[error] : undefined;

  return (
    <Page title="Sign in and security" width="narrow">
      {doneMessage || errorMessage ? (
        <div className="flex flex-col gap-3">
          {doneMessage ? (
            <div role="status">
              <Callout tone="success">{doneMessage}</Callout>
            </div>
          ) : null}
          {errorMessage ? (
            <div role="alert">
              <Callout tone="danger">{errorMessage}</Callout>
            </div>
          ) : null}
        </div>
      ) : null}

      {methods.admin ? (
        <article className="flex gap-3 rounded-lg border bg-card px-4 py-4 shadow-card sm:px-5">
          <ShieldUser aria-hidden className="mt-0.5 size-5 shrink-0 text-primary-text" />
          <div className="flex flex-col gap-1">
            <h2 className="text-heading">You are an admin</h2>
            <p className="text-muted-foreground">
              Admins sign in with a passkey. They can&apos;t reset how they sign in by email or with
              a recovery key. If you lose all your passkeys, ask another admin to reset how you sign
              in.
            </p>
          </div>
        </article>
      ) : null}

      {/* Each card is a busy scope: its actions are done one at a time (see lib/busy.ts). */}
      <SettingsSections>
        <BusyScope>
          <Passkeys methods={methods} />
        </BusyScope>
        {methods.hasPassword ? (
          <BusyScope>
            <Password methods={methods} />
          </BusyScope>
        ) : null}
        {!methods.admin && methods.hasPassword ? (
          <BusyScope>
            <AuthenticatorApp methods={methods} />
          </BusyScope>
        ) : null}
        {!methods.admin ? (
          <BusyScope>
            <EmailRecovery methods={methods} />
          </BusyScope>
        ) : null}
        {!methods.admin &&
        (methods.hasRecoveryKey || !methods.emailRecovery || methods.totpEnabled) ? (
          <BusyScope>
            <RecoveryKey methods={methods} />
          </BusyScope>
        ) : null}
      </SettingsSections>
    </Page>
  );
}

interface Methods {
  methods: GetSignInMethodsResponse;
}

function Passkeys({ methods }: Methods) {
  const hasPasskeys = methods.passkeys.length > 0;
  const replaced = methods.totpEnabled
    ? "Your password and authenticator app"
    : methods.hasPassword
      ? "Your password"
      : undefined;
  // Adding a passkey can end this sign-in, which then asks for the new passkey before the page
  // shows again. A full page load keeps the message through that.
  const adder = useAddPasskey(() => loadNextPage("/me/security?done=passkey-added"));

  return (
    <SettingsSection
      title="Passkeys"
      description={
        <p>
          A passkey lets you sign in with your phone, a security key or your computer&apos;s
          fingerprint reader or PIN, without a password. It is the safest way to sign in.
        </p>
      }
    >
      {hasPasskeys ? (
        <Table aria-label="Your passkeys" className="border-b">
          <TableHeader>
            <TableRow>
              <TableHead>Name</TableHead>
              <TableHead>Added</TableHead>
              {/* On phones it is shown under the name, so that the row fits. */}
              <TableHead className="hidden sm:table-cell">Last used</TableHead>
              <TableHead>
                <span className="sr-only">Actions</span>
              </TableHead>
            </TableRow>
          </TableHeader>
          <TableBody>
            {methods.passkeys.map((passkey) => (
              <PasskeyRow
                key={passkey.credentialId}
                passkey={passkey}
                only={methods.passkeys.length === 1}
                admin={methods.admin}
              />
            ))}
          </TableBody>
        </Table>
      ) : null}
      <CardContent>
        {!hasPasskeys ? <p>You have no passkeys yet.</p> : null}
        {hasPasskeys && !methods.hasPassword ? <p>You sign in with passkeys only.</p> : null}
        {hasPasskeys ? (
          <p>
            Keep a second passkey on another device or security key, so losing one does not lock you
            out. Removing a passkey signs you out of your existing Gamma sessions.
          </p>
        ) : null}
        {hasPasskeys && !methods.admin ? (
          <p>To stop using passkeys, remove your last one and choose a password instead.</p>
        ) : null}
        {methods.hasPassword ? (
          <p>
            <strong>
              Adding a passkey removes your password
              {methods.totpEnabled ? " and authenticator app" : ""}.
            </strong>
          </p>
        ) : null}
        <PasskeyLabelField adder={adder} label="Name of the new passkey" />
      </CardContent>
      <CardFooter>
        <AddPasskeyButton adder={adder} replaces={replaced} />
      </CardFooter>
    </SettingsSection>
  );
}

function PasskeyRow({ passkey, only, admin }: { passkey: Passkey; only: boolean; admin: boolean }) {
  const remove = useChange(SignInMethodsService.method.removePasskey);
  return (
    <TableRow>
      <TableCell className="font-medium break-words">
        {passkey.label}
        <span className="block text-meta font-normal text-muted-foreground sm:hidden">
          Last used {passkey.lastUsed}
        </span>
      </TableCell>
      <TableCell className="whitespace-nowrap text-muted-foreground">{passkey.added}</TableCell>
      <TableCell className="hidden whitespace-nowrap text-muted-foreground sm:table-cell">
        {passkey.lastUsed}
      </TableCell>
      <TableCell className="text-right">
        {only && !admin ? (
          // Users who aren't admins choose a password to sign in with instead.
          <Button variant="destructive" size="sm" asChild>
            <Link to="/me/security/passkeys/replace-with-password">Remove</Link>
          </Button>
        ) : (
          <ConfirmButton
            size="sm"
            title={
              only
                ? `Remove your only passkey ${passkey.label}?`
                : `Remove the passkey ${passkey.label}?`
            }
            description={
              only
                ? "You will be signed out and can't sign in again until another admin resets how you sign in."
                : "You will be signed out of your existing Gamma sessions."
            }
            confirm="Remove"
            action={() => remove.mutateAsync({ credentialId: passkey.credentialId })}
          >
            Remove
          </ConfirmButton>
        )}
      </TableCell>
    </TableRow>
  );
}

function Password({ methods }: Methods) {
  const remove = useChange(SignInMethodsService.method.removePassword);
  return (
    <SettingsSection title="Password">
      <CardContent>
        <p>
          You sign in with your password
          {methods.totpEnabled ? " and a code from your authenticator app" : ""}
          {!methods.totpEnabled && !methods.admin
            ? " and a code sent to your email. A browser where you have entered the code isn't asked again for 30 days, unless you chose otherwise"
            : ""}
          .
        </p>
        <p>
          Adding a passkey replaces your password
          {methods.totpEnabled ? " and authenticator app" : ""}. You then sign in with passkeys
          only.
        </p>
      </CardContent>
      {methods.passkeys.length > 0 ? (
        <CardFooter>
          <ConfirmButton
            title="Remove your password?"
            description="You will only be able to sign in with your passkeys."
            confirm="Remove password"
            action={() => remove.mutateAsync({})}
          >
            Remove password
          </ConfirmButton>
        </CardFooter>
      ) : null}
    </SettingsSection>
  );
}

function AuthenticatorApp({ methods }: Methods) {
  const start = useChange(SignInMethodsService.method.startTotpSetup);
  const disable = useChange(SignInMethodsService.method.disableTotp);
  return (
    <SettingsSection title="Authenticator app" aside={<Status on={methods.totpEnabled} />}>
      <CardContent>
        {methods.totpEnabled ? (
          <p>
            When you sign in with your password, you also enter a code from your authenticator app.
          </p>
        ) : (
          <p>
            Use a code from an authenticator app instead of one sent to your email when you sign in
            with your password. Apps such as the ones built into iOS and many password managers work
            without your inbox.
          </p>
        )}
      </CardContent>
      <CardFooter>
        {methods.totpEnabled ? (
          <ConfirmButton
            title="Remove your authenticator app?"
            description="You will sign in with your password and a code sent to your email."
            confirm="Remove authenticator app"
            action={() => disable.mutateAsync({})}
          >
            Remove authenticator app
          </ConfirmButton>
        ) : (
          <ActionButton action={() => start.mutateAsync({})}>
            Set up an authenticator app
          </ActionButton>
        )}
      </CardFooter>
    </SettingsSection>
  );
}

function EmailRecovery({ methods }: Methods) {
  const disable = useChange(SignInMethodsService.method.disableEmailRecovery);
  const enable = useChange(SignInMethodsService.method.enableEmailRecovery);
  return (
    <SettingsSection title="Email recovery" aside={<Status on={methods.emailRecovery} />}>
      {methods.emailRecovery ? (
        <>
          <CardContent>
            <p>
              If you forget your password or lose your passkeys, you can set up a new way to sign in
              through a link mailed to you. Anyone who can read your email can do that too.
            </p>
            <p>
              You can turn email recovery off. You then get a recovery key to get back in with
              instead, which you must keep safe. If you lose it too, only an admin can let you back
              in.
            </p>
          </CardContent>
          <CardFooter>
            <ActionButton variant="secondary" action={() => disable.mutateAsync({})}>
              Turn off email recovery
            </ActionButton>
          </CardFooter>
        </>
      ) : (
        <>
          <CardContent>
            <p>
              Email recovery is off. If you can&apos;t sign in, you get back in with your recovery
              key.
            </p>
            {methods.recoveryEmailUnverified ? (
              <p>
                An admin recovered your account. Verify a current email address from your profile
                before turning email recovery on.{" "}
                <Link to="/" className="link">
                  Go to your profile
                </Link>{" "}
                and choose Change email. You can also verify your existing address if you still
                control it.
              </p>
            ) : null}
          </CardContent>
          {!methods.recoveryEmailUnverified ? (
            <CardFooter>
              <ActionButton variant="secondary" action={() => enable.mutateAsync({})}>
                Turn on email recovery
              </ActionButton>
            </CardFooter>
          ) : null}
        </>
      )}
    </SettingsSection>
  );
}

function RecoveryKey({ methods }: Methods) {
  const create = useChange(SignInMethodsService.method.createRecoveryKey);
  return (
    <SettingsSection title="Recovery key">
      <CardContent>
        {methods.hasRecoveryKey ? (
          <p>
            You have a recovery key, created {methods.recoveryKeyCreated}. It lets you set up a new
            way to sign in if you lose your passkeys or authenticator app. If you have lost it,
            create a new one. The old one then stops working.
          </p>
        ) : null}
        {!methods.hasRecoveryKey && !methods.emailRecovery ? (
          <div role="alert">
            <Callout tone="warning">
              You have no recovery key, and email recovery is off. Create a recovery key now, or
              only an admin can let you back in if you can&apos;t sign in.
            </Callout>
          </div>
        ) : null}
        {!methods.hasRecoveryKey && methods.emailRecovery && methods.totpEnabled ? (
          <div role="alert">
            <Callout tone="warning">
              You have an authenticator app set up, but no recovery key. Create a recovery key now,
              or only an admin can let you back in if you lose access to your authenticator app.
            </Callout>
          </div>
        ) : null}
      </CardContent>
      <CardFooter>
        <ActionButton variant="secondary" action={() => create.mutateAsync({})}>
          {methods.hasRecoveryKey ? "Create a new recovery key" : "Create a recovery key"}
        </ActionButton>
      </CardFooter>
    </SettingsSection>
  );
}

/** Whether a way of signing in is on, under its title. */
function Status({ on }: { on: boolean }) {
  return (
    <div>
      <Badge variant={on ? "default" : "secondary"} className="mt-2">
        {on ? "On" : "Off"}
      </Badge>
    </div>
  );
}
