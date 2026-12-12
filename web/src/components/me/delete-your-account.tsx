import { useSuspenseQuery } from "@connectrpc/connect-query";
import { Link } from "@tanstack/react-router";
import type { ReactNode } from "react";
import { useId, useState } from "react";
import { PrivateEmail } from "@/components/private-email";
import { Button } from "@/components/ui/button";
import { Page } from "@/components/page";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Label } from "@/components/ui/label";
import { AccountDeletionService, type GetAccountDeletionResponse } from "@/gen/gamma/web/v1/me_pb";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { Field, FieldError } from "@/lib/forms";
import { fieldErrors, loadNextPage, type FieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useMe } from "@/lib/session";
import { useSecretMutation } from "@/lib/secret-mutation";

/** Deleting your account, and what happens to the data that clients have about you. */
export function DeleteYourAccount() {
  const deletion = useSuspenseQuery(AccountDeletionService.method.getAccountDeletion, {}).data;

  const remove = useSecretMutation(AccountDeletionService.method.deleteAccount, {
    // The account is gone, and so is the session: the page leaves for signing in, also once the
    // form is gone, and the form stays disabled, also should the page not open (see
    // loadNextPage).
    onSuccess: () => loadNextPage("/login?deleted"),
    // A failure about a field is shown at it while the form is on the page; any other, or any
    // once the user has left, is told in a message once (see failures.ts).
    meta: fieldFailuresShownInPlace,
  });
  const errors = fieldErrors<keyof DeletionErrors>(remove.error);

  return (
    <Page
      title="Deleting your account"
      width="narrow"
      description={<p>Deleting your account can't be reversed.</p>}
    >
      <DeleteAccountForm
        ownsClients={deletion.ownedClients.length > 0}
        errors={errors}
        onSave={(request) => remove.mutateAsync(request)}
      >
        <p>
          Gamma removes your profile, owned clients, approvals and credentials when deletion
          succeeds. Uploaded avatars are queued for file removal, with retries if storage is
          unavailable.{" "}
          <Link className="link" to="/privacy">
            Read the privacy information
          </Link>{" "}
          for retained request records and contact details. You can contact{" "}
          <a className="link" href="mailto:ita@chalmers.it">
            IT support
          </a>{" "}
          after your account is deleted.
        </p>
        <ClientSections deletion={deletion} />
      </DeleteAccountForm>
    </Page>
  );
}

/** What happens to the data that each kind of client has about you. */
function ClientSections({ deletion }: { deletion: GetAccountDeletionResponse }) {
  const { ownedClients, officialClients, hasClearedDeletionRecords, clientOwners } = deletion;
  return (
    <>
      {officialClients.length > 0 ? (
        <Section id="official-clients-heading" title="Official clients you have approved">
          <List items={officialClients} />
          <p>
            When you delete your account, Gamma's administrators follow up on erasure with these
            clients. Erasure, where applicable, must happen without undue delay. Admins must respond
            to your request within one month.
          </p>
        </Section>
      ) : null}

      {officialClients.length > 0 || hasClearedDeletionRecords ? (
        <Section id="kept-data-heading" title="What Gamma keeps after you delete your account">
          {officialClients.length > 0 ? (
            <p>
              Until a client above has deleted your data, Gamma keeps your user id, your cid and the
              name of the client. After an admin confirms erasure, Gamma keeps a record of that
              confirmation for 365 days. The record has your user id, the id of the client, why your
              data had to be deleted and the dates of what happened. It also identifies the clearing
              admin. It doesn't have your cid or the name of the client. These identifiers are still
              personal data.
            </p>
          ) : null}
          {hasClearedDeletionRecords ? (
            <p>
              You have retracted your approval of official clients before, and admins have recorded
              that those erasure requests were completed. Gamma keeps a record that your data was
              deleted for each of them, for one year after it was confirmed. The record has your
              user id, the id of the client, why your data had to be deleted and the dates of what
              happened.
            </p>
          ) : null}
        </Section>
      ) : null}

      {clientOwners.length > 0 ? (
        <Section id="unofficial-clients-heading" title="Clients made by other users">
          <p>
            These clients are not official, so Gamma can't make sure they delete your data. If you
            want them to, email their owners before you delete your account.
          </p>
          <ul className="flex list-disc flex-col gap-2 pl-6">
            {clientOwners.map((owner) => (
              <li key={owner.email}>
                <strong>{owner.name}</strong> <span>owns {owner.clients.join(", ")}</span>
                <br />
                <PrivateEmail email={owner.email} mailto={owner.mailto} prefix="Email " />
              </li>
            ))}
          </ul>
        </Section>
      ) : null}

      {ownedClients.length > 0 ? (
        <Section id="owned-clients-heading" title="Clients you own">
          <p>Deleting your account also deletes these clients and their credentials from Gamma:</p>
          <List items={ownedClients} />
          <p>
            Gamma cannot delete the data stored in your applications, exports or backups for you.
            Delete all personal information you collected about users through these clients before
            continuing. If you must retain particular data by law, contact{" "}
            <a className="link" href="mailto:ita@chalmers.it">
              IT support
            </a>{" "}
            to resolve that before deleting your account.
          </p>
        </Section>
      ) : null}
    </>
  );
}

type DeletionErrors = FieldErrors<"clientDataDeleted" | "password">;

/** The card of deleting the account: what it means, the confirmations it needs, and its button. */
function DeleteAccountForm({
  ownsClients,
  errors,
  onSave,
  children,
}: {
  ownsClients: boolean;
  errors: DeletionErrors;
  /** Deletes the account, and settles once that has failed. */
  onSave: (request: { password: string; clientDataDeleted: boolean }) => Promise<unknown>;
  /** What deleting the account means. */
  children: ReactNode;
}) {
  const { hasPassword } = useMe();
  const [clientDataDeleted, setClientDataDeleted] = useState(false);

  return (
    <RpcForm
      noValidate
      onSave={(form) => {
        const password = new FormData(form).get("password");
        return onSave({
          password: typeof password === "string" ? password : "",
          clientDataDeleted,
        });
      }}
    >
      <Card>
        <CardContent className="gap-6">
          {children}
          <div className="flex max-w-md flex-col gap-4 border-t pt-5 empty:border-0 empty:pt-0">
            {ownsClients ? (
              <ClientDataConfirmation
                checked={clientDataDeleted}
                onCheckedChange={setClientDataDeleted}
                error={errors.clientDataDeleted}
              />
            ) : null}
            {hasPassword ? (
              <Field label="Confirm password" error={errors.password}>
                {(control) => (
                  <Input
                    {...control}
                    name="password"
                    type="password"
                    autoComplete="current-password"
                  />
                )}
              </Field>
            ) : null}
          </div>
        </CardContent>
        <CardFooter>
          <Button type="submit" variant="destructive">
            Delete the account
          </Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

/** Owners of clients confirm that they deleted what their clients collected. */
function ClientDataConfirmation({
  checked,
  onCheckedChange,
  error,
}: {
  checked: boolean;
  onCheckedChange: (checked: boolean) => void;
  error: string | undefined;
}) {
  const checkboxId = useId();
  return (
    <div className="flex flex-col gap-1.5">
      <div className="flex items-start gap-3">
        <Checkbox
          id={checkboxId}
          className="mt-1"
          checked={checked}
          onCheckedChange={(value) => {
            onCheckedChange(value === true);
          }}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${checkboxId}-error` : undefined}
        />
        <Label htmlFor={checkboxId} className="font-normal">
          I confirm that I have deleted all personal information about users collected through my
          clients.
        </Label>
      </div>
      {error ? (
        <div role="alert">
          <FieldError id={`${checkboxId}-error`}>{error}</FieldError>
        </div>
      ) : null}
    </div>
  );
}

function Section({ id, title, children }: { id: string; title: string; children: ReactNode }) {
  return (
    <section aria-labelledby={id} className="flex flex-col gap-2 border-t pt-5">
      <h3 id={id} className="text-heading">
        {title}
      </h3>
      {children}
    </section>
  );
}

function List({ items }: { items: string[] }) {
  return (
    <ul className="flex list-disc flex-col gap-1 pl-6">
      {items.map((item) => (
        <li key={item}>{item}</li>
      ))}
    </ul>
  );
}
