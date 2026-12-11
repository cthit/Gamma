import { createFileRoute } from "@tanstack/react-router";
import { useState } from "react";
import {
  CancelAndSignOut,
  Divider,
  FlagMessages,
  StepHeading,
  THROTTLED,
} from "@/components/signin/parts";
import { Callout, SignInCard } from "@/components/sign-in-card";
import { loadStep, useSearchFlags } from "@/components/signin/search";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { SignInStepService } from "@/gen/gamma/web/v1/signin_pb";
import { Field, FieldError, NativeForm } from "@/lib/forms";
import {
  describePasskeyError,
  passkeysSupported,
  registerPasskey,
  signInWithPasskey,
} from "@/lib/passkeys";
import { loadNextPage } from "@/lib/rpc";

/**
 * Confirming who you are: signing in again before something sensitive, and admins, who sign in
 * with a passkey. A session that must take another step first is sent there by Gamma.
 */
export const Route = createFileRoute("/_standalone/login/confirm")({
  loader: ({ context, ...load }) =>
    loadStep(context.queryClient, load, SignInStepService.method.getConfirmStep, {}),
  component: Confirm,
});

function Confirm() {
  const flags = useSearchFlags(["throttle", "error", "passkey-added"]);
  const step = Route.useLoaderData();
  const passkeyAdded = flags.includes("passkey-added") || step.passkeyAdded;
  const addsPasskey = step.admin && !step.hasPasskeys && !step.adminConfirmsPassword;
  const confirmsPassword = (!step.admin || step.adminConfirmsPassword) && step.hasPassword;

  return (
    <SignInCard footer={<CancelAndSignOut />}>
      <FlagMessages flags={flags} messages={{ throttle: { tone: "danger", text: THROTTLED } }} />
      {addsPasskey ? <AddPasskey removesTotp={step.totpEnabled} /> : null}
      {step.hasPasskeys ? (
        <PasskeySignIn
          heading={
            passkeyAdded
              ? "Sign in with your new passkey"
              : step.adminNeedsPasskey
                ? "Admins sign in with a passkey"
                : "Confirm that it is you"
          }
          passkeyAdded={passkeyAdded}
          signInAgain={!passkeyAdded && !step.adminNeedsPasskey}
        />
      ) : null}
      {confirmsPassword ? (
        <ConfirmWithPassword
          cid={step.cid}
          afterPasskey={step.hasPasskeys}
          beforeAddingPasskey={step.adminConfirmsPassword}
          wrongPassword={flags.includes("error")}
        />
      ) : null}
    </SignInCard>
  );
}

/** Confirming with the password, after the passkey or instead of one. */
function ConfirmWithPassword({
  cid,
  afterPasskey,
  beforeAddingPasskey,
  wrongPassword,
}: {
  cid: string;
  afterPasskey: boolean;
  beforeAddingPasskey: boolean;
  wrongPassword: boolean;
}) {
  return (
    <>
      {afterPasskey ? (
        <Divider>or with your password</Divider>
      ) : (
        <StepHeading>Confirm that it is you</StepHeading>
      )}
      {beforeAddingPasskey ? <p>Enter your password again before adding a passkey.</p> : null}
      <NativeForm action="/login" className="flex flex-col gap-4">
        <input type="hidden" name="confirming" value="true" />
        <input type="hidden" name="username" value={cid} autoComplete="username" />
        <Field label="Password" error={wrongPassword ? "The password wasn't right." : undefined}>
          {(control) => (
            <Input
              {...control}
              name="password"
              type="password"
              autoComplete="current-password"
              required
            />
          )}
        </Field>
        <Button type="submit" variant="secondary" className="w-full">
          Continue
        </Button>
      </NativeForm>
    </>
  );
}

/** An admin without a passkey adds one, which replaces the password, and then signs in with it. */
function AddPasskey({ removesTotp }: { removesTotp: boolean }) {
  const [label, setLabel] = useState("");
  const [error, setError] = useState<string>();
  const [adding, setAdding] = useState(false);
  const supported = passkeysSupported();

  async function add() {
    setError(undefined);
    setAdding(true);
    try {
      await registerPasskey(label.trim() || "Passkey");
    } catch (failure) {
      setError(describePasskeyError(failure));
      setAdding(false);
      return;
    }
    // Added, and the password removed: adding stays done, whether the next page opens or not.
    await loadNextPage("/login/confirm?passkey-added");
  }

  const shownError = error ?? (supported ? undefined : "This browser doesn't support passkeys.");
  return (
    <section className="flex flex-col gap-4">
      <StepHeading>Add a passkey to continue</StepHeading>
      <p>
        Admins sign in with a passkey. Add one now, for example with your phone, a security key or
        your computer's fingerprint reader, and then sign in with it.
      </p>
      <p>
        <strong>
          Adding a passkey removes your password{removesTotp ? " and authenticator app" : ""}.
        </strong>
      </p>
      <p>
        After signing in, add a second passkey on another device or security key from Sign in and
        security.
      </p>
      <Field label="Name of the passkey">
        {(control) => (
          <Input
            {...control}
            type="text"
            maxLength={60}
            placeholder="My phone"
            value={label}
            onChange={(event) => {
              setLabel(event.target.value);
            }}
          />
        )}
      </Field>
      <div className="flex flex-col gap-2">
        <Button
          className="w-full"
          disabled={!supported || adding}
          onClick={() => {
            void add();
          }}
          aria-describedby={shownError ? "passkey-error" : undefined}
        >
          Add a passkey
        </Button>
        <div role="alert">
          {shownError ? <FieldError id="passkey-error">{shownError}</FieldError> : null}
        </div>
      </div>
    </section>
  );
}

function PasskeySignIn({
  heading,
  passkeyAdded,
  signInAgain,
}: {
  heading: string;
  passkeyAdded: boolean;
  signInAgain: boolean;
}) {
  const [error, setError] = useState<string>();
  const [signingIn, setSigningIn] = useState(false);
  const supported = passkeysSupported();

  async function signIn() {
    setError(undefined);
    setSigningIn(true);
    let next: string;
    try {
      next = await signInWithPasskey();
    } catch (failure) {
      setError(describePasskeyError(failure));
      setSigningIn(false);
      return;
    }
    // Signed in: the sign-in stays done, whether the next page opens or not.
    await loadNextPage(next);
  }

  const shownError = error ?? (supported ? undefined : "This browser doesn't support passkeys.");
  return (
    <section className="flex flex-col gap-4">
      <StepHeading>{heading}</StepHeading>
      {passkeyAdded ? (
        <Callout tone="success">
          <p role="status">
            Your passkey was added and your password was removed. Sign in with your passkey to
            continue.
          </p>
        </Callout>
      ) : null}
      {signInAgain ? <p>Sign in again to continue.</p> : null}
      <div className="flex flex-col gap-2">
        <Button
          className="w-full"
          disabled={!supported || signingIn}
          onClick={() => {
            void signIn();
          }}
          aria-describedby={shownError ? "passkey-error" : undefined}
        >
          Sign in with a passkey
        </Button>
        <div role="alert">
          {shownError ? <FieldError id="passkey-error">{shownError}</FieldError> : null}
        </div>
      </div>
    </section>
  );
}
