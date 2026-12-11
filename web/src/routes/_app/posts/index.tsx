import { createQueryOptions, useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useIsMutating, useQueryClient } from "@tanstack/react-query";
import { ensureQuery, showUnsavedChange } from "@/lib/query";
import { createFileRoute, Link } from "@tanstack/react-router";
import { ArrowDown, ArrowUp, Plus } from "lucide-react";
import {
  clickableRowClass,
  DataTable,
  DataTableColumns,
  DataTableEmpty,
  rowLinkClass,
} from "@/components/data-table";
import { Page } from "@/components/page";
import { refreshPeople } from "@/components/people/queries";
import { Button } from "@/components/ui/button";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { PostService, type ListedPost, type ListPostsResponse } from "@/gen/gamma/web/v1/people_pb";
import { transport } from "@/lib/rpc";
import { useSession } from "@/lib/session";

const listQuery = createQueryOptions(PostService.method.listPosts, {}, { transport });

export const Route = createFileRoute("/_app/posts/")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, PostService.method.listPosts, {}),
  component: Posts,
});

/** The saves of the order of the posts, one after the other. */
const postOrder = { id: "post-order" };

function Posts() {
  const queryClient = useQueryClient();
  const isPostOrder = (mutation: { options: { scope?: { id: string } | undefined } }) =>
    mutation.options.scope?.id === postOrder.id;
  // While moves are saved, the page shows the order they make: loading it again meanwhile, such as
  // when the window gets the focus back, would show an order from before some of them.
  const moving = useIsMutating({ predicate: isPostOrder }) > 0;
  const { posts } = useSuspenseQuery(
    PostService.method.listPosts,
    {},
    { refetchOnWindowFocus: !moving },
  ).data;
  const admin = useSession().user?.admin ?? false;

  const setOrder = useMutation(PostService.method.setPostOrder, {
    // One after the other, so that the last move is the order that is saved.
    scope: postOrder,
    // Once the last move is saved, or one fails, the posts load again: the order as saved.
    onSettled: (_data, error) =>
      error !== null || queryClient.isMutating({ predicate: isPostOrder }) <= 1
        ? refreshPeople(queryClient)
        : undefined,
  });

  /** Moves a post one step, at once on the page, and saves the new order. */
  function move(index: number, by: -1 | 1) {
    const to = index + by;
    const post = posts[index];
    if (!post || to < 0 || to >= posts.length) {
      return;
    }
    const reordered = posts.filter((other) => other.id !== post.id);
    reordered.splice(to, 0, post);
    // Gamma numbers the posts in the order they are given.
    const numbered = reordered.map((post, order) => ({ ...post, order }));
    showUnsavedChange<ListPostsResponse>(queryClient, listQuery.queryKey, (old) => ({
      ...old,
      posts: numbered,
    }));
    // Moves don't wait for one another, so that the buttons keep the focus while a post is moved
    // again and again: each is shown at once, and saved after the ones before it (its scope).
    // Nothing follows a move but loading the order again once the last is saved, and the
    // MutationCache tells a failure.
    void setOrder.mutateAsync({ ids: reordered.map((post) => post.id) }).catch(() => undefined);
  }

  return (
    <Page
      title="Posts"
      titleId="page-title"
      actions={
        admin ? (
          <Button asChild>
            <Link to="/posts/create">
              <Plus aria-hidden />
              Create posts
            </Link>
          </Button>
        ) : null
      }
    >
      <DataTable aria-labelledby="page-title">
        <DataTableColumns
          columns={[{ label: "Order", className: "w-px" }, "English name", "Swedish name"]}
        />
        <TableBody>
          {posts.length === 0 ? (
            <DataTableEmpty colSpan={3}>There are no posts yet.</DataTableEmpty>
          ) : null}
          {posts.map((post, index) => (
            <TableRow key={post.id} className={clickableRowClass}>
              <TableCell>
                <span className="flex items-center gap-2">
                  <span className="min-w-[2ch] text-right text-muted-foreground tabular-nums">
                    {post.order}
                  </span>
                  {admin ? (
                    <MoveButtons
                      post={post}
                      first={index === 0}
                      last={index === posts.length - 1}
                      onMove={(by) => {
                        move(index, by);
                      }}
                    />
                  ) : null}
                </span>
              </TableCell>
              <TableCell>
                <Link to="/posts/$id" params={{ id: post.id }} className={rowLinkClass}>
                  {post.enName}
                </Link>
              </TableCell>
              <TableCell lang="sv">{post.svName}</TableCell>
            </TableRow>
          ))}
        </TableBody>
      </DataTable>
    </Page>
  );
}

/**
 * Moves a post up or down in the list. At either end the button stays, but does nothing, so it
 * keeps the keyboard focus while a post is moved again and again.
 */
function MoveButtons({
  post,
  first,
  last,
  onMove,
}: {
  post: ListedPost;
  first: boolean;
  last: boolean;
  onMove: (by: -1 | 1) => void;
}) {
  return (
    <span className="relative z-10 flex gap-1">
      <Button
        variant="ghost"
        size="icon-sm"
        aria-label={`Move ${post.enName} up`}
        aria-disabled={first || undefined}
        className="aria-disabled:opacity-40"
        onClick={() => {
          onMove(-1);
        }}
      >
        <ArrowUp aria-hidden />
      </Button>
      <Button
        variant="ghost"
        size="icon-sm"
        aria-label={`Move ${post.enName} down`}
        aria-disabled={last || undefined}
        className="aria-disabled:opacity-40"
        onClick={() => {
          onMove(1);
        }}
      >
        <ArrowDown aria-hidden />
      </Button>
    </span>
  );
}
