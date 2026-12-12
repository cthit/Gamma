import { createFileRoute } from "@tanstack/react-router";
import { MessageCard } from "@/components/signin/messages";

/** After activating a cid. Whether the cid may register is never told. */
export const Route = createFileRoute("/_standalone/email-sent")({
  component: EmailSent,
});

function EmailSent() {
  return (
    <MessageCard
      title="An email should be sent to your student email"
      action={
        <a className="link" href="/activate-cid">
          I have not received a code
        </a>
      }
    >
      <p>
        <b>You should have received an email with a link to activate your IT account.</b>
      </p>
      <p>
        If you can't find it, please check your spam folder. There's also a chance that you might
        have typed your CID incorrectly.
      </p>
      <p>
        If you're certain that you've entered your CID correctly but still haven't received the
        account activation email, it could be due to a rate limit. If you suspect this to be the
        case, please contact{" "}
        <a className="link" href="mailto:ita@chalmers.it">
          IT support
        </a>{" "}
        for further assistance.
      </p>
    </MessageCard>
  );
}
