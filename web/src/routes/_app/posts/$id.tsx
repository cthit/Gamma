import { ConfirmButton } from "@/components/confirm-button";
import { PersonAvatar } from "@/components/directory-images";
import { Code } from "@connectrpc/connect";
import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { ensureQuery } from "@/lib/query";
import { createFileRoute, Link, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { MessagePage } from "@/components/error-pages";
import { Page } from "@/components/page";
import { KeyValue, KeyValueRow } from "@/components/people/key-value";
import { PostFields } from "@/components/people/post-fields";
import { postValues } from "@/components/people/post-values";
import { queryKey, refreshPeople } from "@/components/people/queries";
import { Button } from "@/components/ui/button";
import type { ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { PostService, type GetPostResponse } from "@/gen/gamma/web/v1/people_pb";
import { failuresShownInPlaceButStale } from "@/lib/failures";
import { FieldError } from "@/lib/forms";
import { groupAvatarUrl } from "@/lib/images";
import { errorMessage, fieldErrors, hasCode } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useSession } from "@/lib/session";
import { cn } from "@/lib/utils";
import { RouteError } from "@/components/route-error";

export const Route = createFileRoute("/_app/posts/$id")({
  loader: ({ context, params, ...load }) =>
    ensureQuery(context.queryClient, load, PostService.method.getPost, { id: params.id }),
  component: Post,
  errorComponent: PostError,
});

function PostError({ error }: { error: unknown }) {
  const { id } = Route.useParams();
  if (hasCode(error, Code.NotFound)) {
    return (
      <MessagePage title="404 - Not Found">
        <p>Post: [{id}] was not found.</p>
      </MessagePage>
    );
  }
  return <RouteError error={error} />;
}

function Post() {
  const { id } = Route.useParams();
  const post = useSuspenseQuery(PostService.method.getPost, { id }).data;
  const admin = useSession().user?.admin ?? false;
  const [editing, setEditing] = useState(false);

  return (
    <Page
      width="narrow"
      back={{ to: "/posts", label: "Posts" }}
      title={post.enName}
      description={post.svName !== post.enName ? <span lang="sv">{post.svName}</span> : undefined}
    >
      {admin ? (
        editing ? (
          <EditPostCard
            post={post}
            onDone={() => {
              setEditing(false);
            }}
          />
        ) : (
          <PostDetailsCard
            post={post}
            onEdit={() => {
              setEditing(true);
            }}
          />
        )
      ) : null}
      <Holders post={post} />
    </Page>
  );
}

function PostDetailsCard({ post, onEdit }: { post: GetPostResponse; onEdit: () => void }) {
  const navigate = useNavigate();
  const queryClient = useQueryClient();

  const remove = useMutation(PostService.method.deletePost);

  async function deletePost({ leadTo }: ActionContext) {
    await remove.mutateAsync({ id: post.id });
    // The posts page loads the posts again, without this one, before it shows.
    queryClient.removeQueries({ queryKey: queryKey(PostService.method.listPosts) });
    await leadTo(() => navigate({ to: "/posts" }));
    queryClient.removeQueries({
      queryKey: queryKey(PostService.method.getPost, { id: post.id }),
    });
    await refreshPeople(queryClient);
  }

  return (
    // Delete and Edit are done one at a time, and are disabled until the page has left.
    <BusyScope>
      <Card>
        <CardHeader>
          <CardTitle>Post details</CardTitle>
        </CardHeader>
        <CardContent>
          <KeyValue>
            <KeyValueRow name="Swedish name">{post.svName}</KeyValueRow>
            <KeyValueRow name="English name">{post.enName}</KeyValueRow>
            <KeyValueRow name="Email prefix">
              {post.emailPrefix || "This post has no email prefix."}
            </KeyValueRow>
          </KeyValue>
        </CardContent>
        <CardFooter>
          <Button variant="secondary" onClick={onEdit}>
            Edit post
          </Button>
          <ConfirmButton
            title={<>Delete post {post.enName}?</>}
            description="This removes the post from Gamma. A post assigned to a group member cannot be deleted."
            confirm="Delete post"
            action={deletePost}
          >
            Delete
          </ConfirmButton>
        </CardFooter>
      </Card>
    </BusyScope>
  );
}

function EditPostCard({ post, onDone }: { post: GetPostResponse; onDone: () => void }) {
  const queryClient = useQueryClient();
  // The version the form was loaded with, like its fields: saving fails if someone else saved
  // meanwhile, also when a refetch has shown their change in the page around the form.
  const [version] = useState(post.version);

  // A save refused for someone else's change is told in a message wherever the admin is when Gamma
  // answers, with Reload while this page is shown. Other errors are shown in the form.
  const update = useMutation(PostService.method.updatePost, {
    meta: failuresShownInPlaceButStale,
  });
  const errors = fieldErrors(update.error);
  const otherError =
    update.error && !hasCode(update.error, Code.Aborted) && Object.keys(errors).length === 0
      ? errorMessage(update.error)
      : undefined;

  async function save(form: HTMLFormElement) {
    await update.mutateAsync({ id: post.id, version, ...postValues(form) });
    await refreshPeople(queryClient);
  }

  return (
    <RpcForm onSave={save} onSaved={onDone} noValidate>
      <Card>
        <CardHeader>
          <CardTitle>Post details</CardTitle>
        </CardHeader>
        <CardContent>
          <div className="flex flex-col gap-5">
            <PostFields defaults={post} errors={errors} />
            {otherError ? (
              <div role="alert">
                <FieldError>{otherError}</FieldError>
              </div>
            ) : null}
          </div>
        </CardContent>
        <CardFooter>
          <Button variant="secondary" onClick={onDone}>
            Cancel
          </Button>
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

function Holders({ post }: { post: GetPostResponse }) {
  if (post.holders.length === 0) {
    return <p className="text-muted-foreground">No one has been {post.enName} yet.</p>;
  }
  return (
    <ul
      aria-label={`Who has been ${post.enName}`}
      className="divide-y overflow-hidden rounded-lg border bg-card shadow-card"
    >
      {post.holders.map((row) => (
        <li
          key={row.superGroupId}
          className="grid grid-cols-1 items-center gap-3 px-4 py-4 sm:px-5 md:grid-cols-[minmax(0,14rem)_minmax(0,1fr)] md:gap-5"
        >
          <Link
            to="/super-groups/$id"
            params={{ id: row.superGroupId }}
            className="flex min-w-0 items-center gap-3 text-heading break-words hover:text-primary-text hover:underline"
          >
            <img
              src={groupAvatarUrl(row.latestGroupId, row.latestGroupAvatarVersion)}
              alt=""
              width={40}
              height={40}
              className={cn(
                "size-10 shrink-0 rounded-full border bg-muted object-cover",
                row.alumni && "grayscale-85 sepia-30",
              )}
            />
            <span>{row.superGroupName}</span>
          </Link>
          <ul className="flex flex-wrap gap-x-6 gap-y-3">
            {row.holders.map((holder) => (
              <li
                key={`${holder.groupId}-${holder.userId}`}
                className="grid grid-cols-[2.5rem_auto] grid-rows-2 items-center gap-x-3"
              >
                <PersonAvatar
                  id={holder.userId}
                  version={holder.avatarVersion}
                  name={holder.nick}
                  size={40}
                  lazy
                  className="row-span-2"
                />
                <Link
                  to="/users/$id"
                  params={{ id: holder.userId }}
                  className="inline-flex min-h-6 items-center justify-self-start font-semibold hover:text-primary-text hover:underline"
                >
                  {holder.nick}
                </Link>
                <Link
                  to="/super-groups/$id"
                  params={{ id: row.superGroupId }}
                  hash={`g-${holder.groupId}`}
                  className="inline-flex min-h-6 items-center justify-self-start text-meta text-muted-foreground tabular-nums hover:text-foreground hover:underline"
                >
                  {holder.groupLabel}
                </Link>
              </li>
            ))}
          </ul>
        </li>
      ))}
    </ul>
  );
}
