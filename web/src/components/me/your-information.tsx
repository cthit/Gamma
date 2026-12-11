import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { Link } from "@tanstack/react-router";
import { useEffect, useRef, useState, type ReactNode } from "react";
import { ActionButton } from "@/components/action-button";
import { Button } from "@/components/ui/button";
import { BusyScope } from "@/lib/busy-scope";
import { useSecretMutation } from "@/lib/secret-mutation";
import { FormFields } from "@/components/form-actions";
import { SettingsSection } from "@/components/section";
import { CardContent, CardFooter } from "@/components/ui/card";
import { Input } from "@/components/ui/input";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { MeService, type GetMeResponse } from "@/gen/gamma/web/v1/me_pb";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { Field } from "@/lib/forms";
import { formValues } from "@/lib/form-submit";
import { useSavedChanges, type Saved } from "@/lib/query";
import { fieldErrors, loadNextPage } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useMe } from "@/lib/session";
import { toast } from "@/lib/toast";
import { reloadMe } from "./queries";

type Mode = "view" | "edit" | "password" | "email";

const languages: Record<string, string> = { SV: "Swedish", EN: "English" };

type Profile = Pick<GetMeResponse, "nick" | "firstName" | "lastName" | "language">;

/** Your information, and the forms that change it in its place. */
export function YourInformation({ me }: { me: GetMeResponse }) {
  const [mode, setMode] = useState<Mode>("view");
  const { dataUpdatedAt } = useSuspenseQuery(MeService.method.getMe, {});
  // What the last edit saved, shown until you have loaded again: the answer is never shown in
  // what you load, which has no versions (see reloadMe).
  const lastSaves = useSavedChanges<Profile>({ version: undefined, dataUpdatedAt });
  const shown = lastSaves.shown ? { ...me, ...lastSaves.shown } : me;
  const close = () => {
    setMode("view");
  };

  switch (mode) {
    case "edit":
      return <EditForm me={shown} onSaved={lastSaves.record} onClose={close} />;
    case "password":
      return <PasswordForm onClose={close} />;
    case "email":
      return <EmailForm onClose={close} />;
    default:
      return <Information me={shown} onEdit={setMode} />;
  }
}

function Information({ me, onEdit }: { me: GetMeResponse; onEdit: (mode: Mode) => void }) {
  const { hasPassword } = useMe();
  // These ask for the sign-in step they need, such as confirming the sign-in, before the form
  // is shown, so that nothing typed is lost to it.
  const preparePassword = useMutation(MeService.method.prepareChangePassword);
  const prepareEmail = useMutation(MeService.method.prepareEmailChange);

  return (
    // Its buttons are done one at a time.
    <BusyScope>
      <SettingsSection
        title="Your information"
        description={<p>Your name, nick, email and language, and how you sign in.</p>}
      >
        <CardContent>
          {me.recoveryEmailUnverified ? (
            <div className="flex flex-col gap-2 rounded-md border border-warning-text/25 bg-warning-soft px-4 py-3 text-warning-text">
              <h3 className="font-semibold">Check your email address</h3>
              <p>
                An admin recovered your account or changed your email. Make sure the email below is
                one you can still access. Choose Change email to verify this address or enter a new
                one if your old student email no longer works.
              </p>
              <p>Email recovery stays off until you verify an address and choose to turn it on.</p>
            </div>
          ) : null}
          <dl className="grid gap-x-6 gap-y-4 sm:grid-cols-2">
            <Fact name="First name">{me.firstName}</Fact>
            <Fact name="Last name">{me.lastName}</Fact>
            <Fact name="Nick">{me.nick}</Fact>
            <Fact name="Email">{me.email}</Fact>
            <Fact name="Acceptance year">{me.acceptanceYear}</Fact>
            <Fact name="Cid">
              <span className="mono">{me.cid}</span>
            </Fact>
            <Fact name="Preferred language">{languages[me.language] ?? ""}</Fact>
            <Fact name="Have you attended GDPR training?">{me.gdprTrained ? "Yes" : "No"}</Fact>
            {me.admin ? <Fact name="Is admin?">Yes</Fact> : null}
          </dl>
        </CardContent>
        <CardFooter>
          <Button
            variant="secondary"
            onClick={() => {
              onEdit("edit");
            }}
          >
            Edit
          </Button>
          {hasPassword ? (
            <ActionButton
              variant="secondary"
              action={async ({ shown }) => {
                await preparePassword.mutateAsync({});
                if (shown()) {
                  onEdit("password");
                }
              }}
            >
              Change password
            </ActionButton>
          ) : null}
          <ActionButton
            variant="secondary"
            action={async ({ shown }) => {
              await prepareEmail.mutateAsync({});
              if (shown()) {
                onEdit("email");
              }
            }}
          >
            Change email
          </ActionButton>
          <Button asChild variant="secondary">
            <Link to="/me/security">Sign in and security</Link>
          </Button>
        </CardFooter>
      </SettingsSection>
    </BusyScope>
  );
}

function Fact({ name, children }: { name: string; children: ReactNode }) {
  return (
    <div className="grid content-start gap-1">
      <dt className="text-meta font-medium text-muted-foreground">{name}</dt>
      <dd className="break-words">{children}</dd>
    </div>
  );
}

/**
 * A form in place of the information card, with Cancel and the submit button at the bottom. It
 * opens on a button press, so its first field takes the focus.
 */
function FormCard<const Name extends string>({
  title,
  description,
  columns = 1,
  submit,
  fields,
  onSave,
  onClose,
  children,
}: {
  title: string;
  description?: ReactNode;
  columns?: 1 | 2;
  submit: string;
  /** The fields that `onSave` reads. */
  fields: readonly Name[];
  /** Saves the values, and settles once that is done or has failed. */
  onSave: (values: Record<Name, string>) => Promise<unknown>;
  /** Closes the form, also once it is saved. */
  onClose: () => void;
  children: ReactNode;
}) {
  const formRef = useRef<HTMLFormElement>(null);
  useEffect(() => {
    formRef.current?.querySelector<HTMLElement>("input, select, textarea")?.focus();
  }, []);

  return (
    <SettingsSection title={title} description={description}>
      <RpcForm
        ref={formRef}
        onSave={(form) => onSave(formValues(form, fields))}
        onSaved={onClose}
        noValidate
        className="flex flex-col"
      >
        <CardContent>
          <FormFields columns={columns}>{children}</FormFields>
        </CardContent>
        <CardFooter>
          <Button variant="secondary" onClick={onClose}>
            Cancel
          </Button>
          <Button type="submit">{submit}</Button>
        </CardFooter>
      </RpcForm>
    </SettingsSection>
  );
}

function EditForm({
  me,
  onSaved,
  onClose,
}: {
  me: GetMeResponse;
  /** Told what was saved, to show until you have loaded again. */
  onSaved: (profile: Profile, saved: Saved) => void;
  onClose: () => void;
}) {
  const queryClient = useQueryClient();
  const update = useMutation(MeService.method.updateMe, { meta: fieldFailuresShownInPlace });
  const errors = fieldErrors<"nick" | "firstName" | "lastName" | "language">(update.error);

  async function save(profile: Profile) {
    await update.mutateAsync(profile);
    onSaved(profile, await reloadMe(queryClient));
    toast.success("You have successfully edited your information");
  }

  return (
    <FormCard
      title="Editing your information"
      description={<p>Everyone in Gamma can see your name and nick.</p>}
      columns={2}
      submit="Save"
      fields={["nick", "firstName", "lastName", "language"]}
      onClose={onClose}
      onSave={save}
    >
      <Field label="Nick" error={errors.nick}>
        {(control) => (
          <Input {...control} name="nick" defaultValue={me.nick} autoComplete="nickname" />
        )}
      </Field>
      <Field label="First name" error={errors.firstName}>
        {(control) => (
          <Input
            {...control}
            name="firstName"
            defaultValue={me.firstName}
            autoComplete="given-name"
          />
        )}
      </Field>
      <Field label="Last name" error={errors.lastName}>
        {(control) => (
          <Input
            {...control}
            name="lastName"
            defaultValue={me.lastName}
            autoComplete="family-name"
          />
        )}
      </Field>
      <Field label="Language" error={errors.language}>
        {(control) => (
          <NativeSelect {...control} name="language" defaultValue={me.language}>
            <NativeSelectOption value="SV">Swedish</NativeSelectOption>
            <NativeSelectOption value="EN">English</NativeSelectOption>
          </NativeSelect>
        )}
      </Field>
    </FormCard>
  );
}

function PasswordForm({ onClose }: { onClose: () => void }) {
  // The passwords are never kept (see lib/secret-mutation.ts).
  const change = useSecretMutation(MeService.method.changePassword, {
    meta: fieldFailuresShownInPlace,
    // Every session was signed out, this one included: the page leaves for signing in, also once
    // the form is gone, and the form stays disabled, also should the page not open (see
    // loadNextPage).
    onSuccess: () => loadNextPage("/login?security-changed"),
  });
  const errors = fieldErrors<"currentPassword" | "newPassword" | "confirmNewPassword">(
    change.error,
  );

  return (
    <FormCard
      title="Creating a new password"
      description={<p>Saving a new password signs you out everywhere, here too.</p>}
      submit="Save new password"
      fields={["currentPassword", "newPassword", "confirmNewPassword"]}
      onClose={onClose}
      onSave={(values) => change.mutateAsync(values)}
    >
      <Field label="Current password" error={errors.currentPassword}>
        {(control) => (
          <Input
            {...control}
            name="currentPassword"
            type="password"
            autoComplete="current-password"
          />
        )}
      </Field>
      <Field label="New password" error={errors.newPassword}>
        {(control) => (
          <Input {...control} name="newPassword" type="password" autoComplete="new-password" />
        )}
      </Field>
      <Field label="Confirm new password" error={errors.confirmNewPassword}>
        {(control) => (
          <Input
            {...control}
            name="confirmNewPassword"
            type="password"
            autoComplete="new-password"
          />
        )}
      </Field>
    </FormCard>
  );
}

function EmailForm({ onClose }: { onClose: () => void }) {
  const { hasPassword } = useMe();
  // The password is never kept (see lib/secret-mutation.ts).
  const request = useSecretMutation(MeService.method.requestEmailChange, {
    meta: fieldFailuresShownInPlace,
  });
  const errors = fieldErrors<"newEmail" | "currentPassword">(request.error);

  async function save(values: { newEmail: string; currentPassword: string }) {
    await request.mutateAsync(values);
    toast.success(
      `We sent a confirmation link to ${values.newEmail}. Your email changes once you open it.`,
    );
  }

  return (
    <FormCard
      title="Changing your email"
      description={
        <p>
          We will send a confirmation link to the new email. Your email changes once you open that
          link.
        </p>
      }
      submit="Send confirmation link"
      fields={["newEmail", "currentPassword"]}
      onClose={onClose}
      // Without a password, the form has no such field, and Gamma gets "".
      onSave={save}
    >
      <Field label="New email" error={errors.newEmail}>
        {(control) => <Input {...control} name="newEmail" type="email" autoComplete="email" />}
      </Field>
      {hasPassword ? (
        <Field label="Current password" error={errors.currentPassword}>
          {(control) => (
            <Input
              {...control}
              name="currentPassword"
              type="password"
              autoComplete="current-password"
            />
          )}
        </Field>
      ) : (
        <p>You confirmed that it is you with your passkey, so no password is needed.</p>
      )}
    </FormCard>
  );
}
