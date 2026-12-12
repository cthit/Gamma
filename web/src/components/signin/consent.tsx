import { Check, ExternalLink } from "lucide-react";
import { PrivateEmail } from "@/components/private-fields";
import { StepHeading } from "@/components/signin/parts";
import { Callout, SignInCard } from "@/components/sign-in-card";
import { Button } from "@/components/ui/button";
import type { Consent } from "@/gen/gamma/web/v1/signin_pb";
import { NativeForm } from "@/lib/forms";
import { useOnlyAnswer } from "@/lib/native-form-posted";

/**
 * Asks whether to authorize a client. Both answers are posted to Gamma's authorization endpoint:
 * authorizing sends the scopes, denying sends none.
 */
export function ConsentPage({
  consent,
  clientId,
  state,
}: {
  consent: Consent;
  clientId: string;
  state: string;
}) {
  // Both answers are disabled once either is posted, for as long as the page is shown: a denial
  // must never follow an authorization that may still reach Gamma, nor the other way around.
  const answered = useOnlyAnswer();
  const posted = answered !== "ready";
  const shared = [
    "First and last name",
    ...(consent.emailScope ? ["Email"] : []),
    "Nickname",
    "Preferred language",
    "Cid",
    "Authorities",
    "Groups that you're apart of",
  ];
  return (
    <SignInCard
      wide
      footer={
        <div className="flex flex-col-reverse gap-2 sm:flex-row sm:justify-end [&>form]:max-sm:w-full [&_button]:max-sm:w-full">
          <NativeForm action="/oauth2/authorize">
            <input type="hidden" name="client_id" value={clientId} />
            <input type="hidden" name="state" value={state} />
            <Button type="submit" variant="secondary" disabled={posted}>
              Deny
            </Button>
          </NativeForm>
          <NativeForm action="/oauth2/authorize">
            <input type="hidden" name="client_id" value={clientId} />
            <input type="hidden" name="state" value={state} />
            {consent.scopes.map((scope) => (
              <input key={scope} type="hidden" name="scope" value={scope} />
            ))}
            <Button type="submit" disabled={posted}>
              Authorize
            </Button>
          </NativeForm>
        </div>
      }
    >
      <StepHeading>Do you want to authorize {consent.clientName} to access:</StepHeading>
      {answered === "stalled" ? (
        <Callout tone="warning" className="flex flex-col items-start gap-3">
          <p role="alert">
            Gamma hasn&apos;t answered yet. Reload the page to see whether your answer went through.
          </p>
          <Button
            type="button"
            variant="secondary"
            onClick={() => {
              window.location.reload();
            }}
          >
            Reload page
          </Button>
        </Callout>
      ) : null}
      {consent.owner ? (
        <Callout tone="danger" className="flex flex-col gap-2">
          <p>
            Warning! This application you are authorizing Gamma with is not an approved, official
            client.
          </p>
          <p>It is created, and owned by {consent.owner.name}</p>
          {consent.owner.email ? (
            <p>
              If you have questions about it, email the owner at{" "}
              <PrivateEmail email={consent.owner.email} mailto={consent.owner.mailto} />.
            </p>
          ) : null}
        </Callout>
      ) : null}
      <ul className="flex flex-col gap-2 rounded-md border bg-muted px-4 py-3">
        {shared.map((item) => (
          <li key={item} className="flex items-center gap-2">
            <Check aria-hidden className="size-4 shrink-0 text-primary-text" />
            {item}
          </li>
        ))}
      </ul>
    </SignInCard>
  );
}

/** Why a client can't be authorized, such as a missing parameter or an unknown client. */
export function ConsentIssuePage({ title, description }: { title: string; description: string }) {
  return (
    <SignInCard>
      <StepHeading>{title}</StepHeading>
      <p>{description}</p>
      <p>
        Read more how to authorize with gamma here:{" "}
        <a
          className="link break-all"
          href="https://github.com/cthit/Gamma/wiki/Authenticating-With-Gamma"
          target="_blank"
          rel="noopener noreferrer"
        >
          github.com/cthit/Gamma/wiki/Authenticating-With-Gamma
          <ExternalLink aria-hidden className="ml-1 inline size-3.5 align-baseline" />
          <span className="sr-only"> (opens in a new tab)</span>
        </a>
      </p>
    </SignInCard>
  );
}
