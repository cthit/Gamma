import { Code } from "@connectrpc/connect";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { useState, type ReactNode } from "react";
import { Page } from "@/components/page";
import { PrivateEmail } from "@/components/private-fields";
import { rawSearch, useSearchParam } from "@/components/signin/search";
import { loadSecretStep, useSecretStep } from "@/components/security/data";
import { meQuery } from "@/components/me/queries";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { MeService } from "@/gen/gamma/web/v1/me_pb";
import { errorMessage, hasCode } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useSecretMutation } from "@/lib/secret-mutation";
import { secretRoute } from "@/lib/secret-route";

/** The page that the link mailed to a new email opens. */
export const Route = createFileRoute("/_app/me/confirm-email")({
  ...secretRoute,
  // The token as the link has it: parsing the search as JSON could change it. It is a secret, so
  // the page reads it from the url, and what Gamma answers for it is forgotten with the page (see
  // useSecretStep): only the url has it, and the page while shown.
  loader: async ({ context, ...load }) => {
    await loadSecretStep(context.queryClient, load, MeService.method.getEmailChange, {
      token: rawSearch(load.location).get("token") ?? "",
    });
  },
  component: ConfirmEmail,
});

const badLink =
  "The confirmation link is invalid, has expired or has already been used. Make sure you are signed in to the account that asked for the change, or ask for a new link from your account page.";

function ConfirmEmail() {
  const token = useSearchParam("token");
  const change = useSecretStep(MeService.method.getEmailChange, { token });
  const queryClient = useQueryClient();
  // The email it was changed to, once it is.
  const [changedTo, setChangedTo] = useState<string>();
  const confirm = useSecretMutation(MeService.method.confirmEmailChange, {
    onSuccess: () => queryClient.invalidateQueries({ queryKey: meQuery().queryKey }),
    // A link that can't be used is shown on the page; anything else is told in a message.
    meta: { shownInPlace: (error) => hasCode(error, Code.FailedPrecondition) },
  });

  if (changedTo !== undefined) {
    return (
      <MessageCard title="Your email has been changed" actions={<GoHome />}>
        <p>
          Your email is now{" "}
          <strong>
            <PrivateEmail email={changedTo} />
          </strong>
          .
        </p>
      </MessageCard>
    );
  }

  if (!change.valid || hasCode(confirm.error, Code.FailedPrecondition)) {
    return (
      <MessageCard title="Could not change your email" actions={<GoHome />}>
        <p>{confirm.error ? errorMessage(confirm.error) : badLink}</p>
      </MessageCard>
    );
  }

  return (
    <RpcForm
      className="w-full"
      onSave={async () => {
        setChangedTo((await confirm.mutateAsync({ token })).newEmail);
      }}
    >
      <MessageCard
        title="Confirm your new email"
        actions={
          <>
            <Button asChild variant="secondary">
              <Link to="/">Cancel</Link>
            </Button>
            <Button type="submit">Confirm new email</Button>
          </>
        }
      >
        <p>
          Your email will be changed to{" "}
          <strong>
            <PrivateEmail email={change.newEmail} />
          </strong>
          .
        </p>
      </MessageCard>
    </RpcForm>
  );
}

function GoHome() {
  return (
    <Button asChild>
      <Link to="/">Go to your account</Link>
    </Button>
  );
}

/** A step of changing your email: a page with a card of text and its actions. */
function MessageCard({
  title,
  children,
  actions,
}: {
  title: string;
  children: ReactNode;
  actions: ReactNode;
}) {
  return (
    <Page title={title} width="narrow">
      <Card>
        <CardContent>{children}</CardContent>
        <CardFooter>{actions}</CardFooter>
      </Card>
    </Page>
  );
}
