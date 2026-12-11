import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { UnauthorizedPage } from "@/components/error-pages";
import { PostFields } from "@/components/people/post-fields";
import { postValues } from "@/components/people/post-values";
import { refreshPeople } from "@/components/people/queries";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { Page } from "@/components/page";
import { PostService } from "@/gen/gamma/web/v1/people_pb";
import { everyFailureShownInPlace } from "@/lib/failures";
import { FieldError } from "@/lib/forms";
import { errorMessage, fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useSession } from "@/lib/session";
import type { ActionContext } from "@/lib/busy";

export const Route = createFileRoute("/_app/posts/create")({
  component: CreatePost,
});

function CreatePost() {
  const { user } = useSession();
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const create = useMutation(PostService.method.createPost, {
    meta: everyFailureShownInPlace,
  });
  const errors = fieldErrors(create.error);
  const otherError =
    create.error && Object.keys(errors).length === 0 ? errorMessage(create.error) : undefined;

  // Only admins create posts, which Gamma checks.
  if (!user?.admin) {
    return <UnauthorizedPage />;
  }

  async function submit(form: HTMLFormElement, { leadTo }: ActionContext) {
    const { id } = await create.mutateAsync(postValues(form));
    await refreshPeople(queryClient);
    // Not once the admin has started to go elsewhere meanwhile.
    await leadTo(() => navigate({ to: "/posts/$id", params: { id } }));
  }

  return (
    <Page width="narrow" back={{ to: "/posts", label: "Posts" }} title="Create post">
      <RpcForm onSave={submit} noValidate>
        <Card>
          <CardContent className="gap-5">
            <PostFields errors={errors} />
            {otherError ? (
              <div role="alert">
                <FieldError>{otherError}</FieldError>
              </div>
            ) : null}
          </CardContent>
          <CardFooter>
            <Button type="submit">Create</Button>
          </CardFooter>
        </Card>
      </RpcForm>
    </Page>
  );
}
