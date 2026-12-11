import { createFileRoute } from "@tanstack/react-router";
import { CreateClientForm } from "@/components/clients/create-client-form";

export const Route = createFileRoute("/_app/my-clients/create")({
  component: CreateMyClient,
});

function CreateMyClient() {
  return (
    <CreateClientForm
      title="Create new client"
      intro={
        <div className="flex flex-col gap-3">
          <p>
            This client will be created in your name, and will be shown everytime a user attempts to
            authenticate with gamma to your client.
          </p>
          <p>
            Your email is shown to users who are asked to approve your client, so that they can ask
            you questions, and to users who have approved it, on the page for deleting their
            account, so that they can ask you to delete the data your client has about them. It is
            only shown to users who are signed in to Gamma, never to anyone who is not.
          </p>
        </div>
      }
    />
  );
}
