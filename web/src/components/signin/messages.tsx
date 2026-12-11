import type { ReactNode } from "react";
import { StepHeading } from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { Button } from "@/components/ui/button";

/** A page that only tells something, such as that a link no longer works. */
export function MessageCard({
  title,
  children,
  action,
}: {
  title: string;
  children: ReactNode;
  action: ReactNode;
}) {
  return (
    <SignInCard
      footer={
        <div className="flex flex-wrap items-center gap-3 font-medium [&_a.link]:inline-flex [&_a.link]:min-h-10 [&_a.link]:items-center sm:[&_a.link]:min-h-6">
          {action}
        </div>
      }
    >
      <StepHeading>{title}</StepHeading>
      {children}
    </SignInCard>
  );
}

export function RegistrationLinkBad() {
  return (
    <MessageCard
      title="Bad token"
      action={
        <a className="link" href="/activate-cid">
          Register
        </a>
      }
    >
      <p>It seems like the register account link has been expired. Please request a new token.</p>
    </MessageCard>
  );
}

export function RegistrationStopped() {
  return (
    <MessageCard
      title="Too many wrong codes"
      action={
        <a className="link" href="/activate-cid">
          Request a new registration link
        </a>
      }
    >
      <p>
        Too many wrong codes were entered, so this registration link has been ended. What you
        entered has been deleted.
      </p>
      <p>
        Request a new registration link to start over. If you need help, contact{" "}
        <a className="link" href="mailto:ita@chalmers.it">
          ita@chalmers.it
        </a>
        .
      </p>
    </MessageCard>
  );
}

export function PasswordResetLinkBad() {
  return (
    <MessageCard
      title="Bad token"
      action={
        <a className="link" href="/forgot-password">
          Forgot password
        </a>
      }
    >
      <p>It seems like the reset password link has been expired. Please request a new token.</p>
    </MessageCard>
  );
}

export function AdminRecoveryLinkBad() {
  return (
    <MessageCard
      title="Recovery link no longer valid"
      action={
        <Button asChild variant="secondary">
          <a href="/login">Back to signing in</a>
        </Button>
      }
    >
      <p>
        This recovery link is invalid, has expired, or has already been used. Ask an admin for a new
        recovery link.
      </p>
    </MessageCard>
  );
}
