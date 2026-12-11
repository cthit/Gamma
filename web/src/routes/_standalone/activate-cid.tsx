import { useMutation } from "@connectrpc/connect-query";
import { useSearchFlags } from "@/components/signin/search";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { FlagMessages, FormError, StepHeading } from "@/components/signin/parts";
import { SignInCard } from "@/components/sign-in-card";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { RegistrationService } from "@/gen/gamma/web/v1/signin_pb";
import { Field } from "@/lib/forms";
import { everyFailureShownInPlace } from "@/lib/failures";
import { formValues } from "@/lib/form-submit";
import { errorMessage, fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";

/** The start of creating an account: Gamma mails a registration link to the cid's student email. */
export const Route = createFileRoute("/_standalone/activate-cid")({
  component: ActivateCid,
});

function ActivateCid() {
  const flags = useSearchFlags(["cancelled"]);
  const navigate = useNavigate();
  const activate = useMutation(RegistrationService.method.activateCid, {
    meta: everyFailureShownInPlace,
  });
  const errors = fieldErrors<"cid">(activate.error);

  return (
    <SignInCard>
      <RpcForm
        className="flex flex-col gap-4"
        onSave={async (form, { leadTo }) => {
          const { cid } = formValues(form, ["cid"]);
          await activate.mutateAsync({ cid });
          await leadTo(() => navigate({ href: "/email-sent" }));
        }}
      >
        <StepHeading>Activate cid</StepHeading>
        <FlagMessages
          flags={flags}
          messages={{
            cancelled: {
              tone: "success",
              text: "Your registration was cancelled. What you entered has been deleted, and the registration link no longer works.",
            },
          }}
        />
        <p>Enter cid to start process of creating an account.</p>
        <p>
          If you are an IT student, your cid should be on the allowed list of people who can create
          an account.
        </p>
        <Field label="Cid" error={errors.cid}>
          {(control) => <Input {...control} name="cid" type="text" />}
        </Field>
        <FormError>
          {activate.error && !errors.cid ? errorMessage(activate.error) : undefined}
        </FormError>
        <Button type="submit" className="w-full">
          Activate cid
        </Button>
      </RpcForm>
    </SignInCard>
  );
}
