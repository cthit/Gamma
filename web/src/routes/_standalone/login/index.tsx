import { createFileRoute } from "@tanstack/react-router";
import { EmailInput } from "@/components/private-email";
import { useSearchFlags } from "@/components/signin/search";
import { useState } from "react";
import { Callout, SignInCard } from "@/components/sign-in-card";
import { Divider, FooterLinks } from "@/components/signin/parts";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { Field, FieldError, NativeForm } from "@/lib/forms";
import { describePasskeyError, passkeysSupported, signInWithPasskey } from "@/lib/passkeys";
import { loadNextPage } from "@/lib/rpc";

/** Each message is a query parameter that Gamma redirects here with. */
const messages = {
  error: {
    tone: "danger",
    text: "Invalid credentials or locked account due to system migration. Password reset may be needed.",
  },
  logout: { tone: "neutral", text: "You have been logged out." },
  throttle: {
    tone: "danger",
    text: "You have been throttled for attempting to sign in too many times...",
  },
  deleted: { tone: "neutral", text: "Your account has been deleted." },
  "account-created": { tone: "success", text: "Your account has been created." },
  "account-needs-sign-in": {
    tone: "neutral",
    text: 'Your account was created, but you haven\'t set up how to sign in yet. Use "Forgot password" below to add a passkey or password.',
  },
  "password-reset": { tone: "success", text: "Your password was reset." },
  "security-changed": {
    tone: "success",
    text: "Your sign-in settings changed and your previous Gamma sessions were revoked. Sign in again to continue.",
  },
  "sign-in-setup-expired": {
    tone: "danger",
    text: "Setting up how you sign in has ended, since it took too long or your account changed. Start over through the forgot password page or with your recovery key.",
  },
  "sign-in-ready": { tone: "success", text: "You're all set. Sign in with what you just set up." },
} as const;

type Message = keyof typeof messages;

const flagNames = ["authorizing", ...(Object.keys(messages) as Message[])];

export const Route = createFileRoute("/_standalone/login/")({
  component: Login,
});

function Login() {
  // Gamma adds flags without values, such as ?error. Only their presence matters.
  const flags = useSearchFlags(flagNames);
  const [passkeyError, setPasskeyError] = useState<string>();
  const [signingIn, setSigningIn] = useState(false);
  const supported = passkeysSupported();

  async function passkey() {
    setPasskeyError(undefined);
    setSigningIn(true);
    let next: string;
    try {
      next = await signInWithPasskey();
    } catch (error) {
      setPasskeyError(describePasskeyError(error));
      setSigningIn(false);
      return;
    }
    // Signed in: the sign-in stays done, whether the next page opens or not.
    await loadNextPage(next);
  }

  const shown = flags.filter((flag): flag is Message => flag !== "authorizing");

  return (
    <SignInCard
      footer={
        <>
          {shown.length > 0 ? (
            <div role="status" className="flex flex-col gap-2">
              {shown.map((flag) => (
                <Callout key={flag} tone={messages[flag].tone}>
                  {messages[flag].text}
                </Callout>
              ))}
            </div>
          ) : (
            <div role="status" />
          )}
          <FooterLinks>
            <a className="link" href="/activate-cid">
              Register
            </a>
            <a className="link" href="/forgot-password">
              Forgot password
            </a>
            <a className="link" href="/login/recovery">
              Use a recovery key
            </a>
          </FooterLinks>
        </>
      }
    >
      {flags.includes("authorizing") ? (
        <p>Before deciding on authorizing the client, please verify your identity</p>
      ) : null}
      <div className="flex flex-col gap-2">
        <Button
          className="w-full"
          disabled={!supported || signingIn}
          onClick={() => {
            void passkey();
          }}
          aria-describedby={passkeyError || !supported ? "passkey-sign-in-error" : undefined}
        >
          Sign in with a passkey
        </Button>
        {passkeyError || !supported ? (
          <div role="alert">
            <FieldError id="passkey-sign-in-error">
              {passkeyError ?? "This browser doesn't support passkeys."}
            </FieldError>
          </div>
        ) : null}
      </div>
      <Divider>or with your password</Divider>
      <NativeForm action="/login" className="flex flex-col gap-4">
        <Field label="Cid or email">
          {(control) => (
            <EmailInput {...control} name="username" type="text" autoComplete="username" />
          )}
        </Field>
        <Field label="Password">
          {(control) => (
            <Input {...control} name="password" type="password" autoComplete="current-password" />
          )}
        </Field>
        <Button type="submit" variant="secondary" className="w-full">
          Login
        </Button>
      </NativeForm>
    </SignInCard>
  );
}
