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
import { refreshDirectory } from "@/lib/refresh-directory";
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

const postOrder = { id: "post-order" };

function Posts() {
  const queryClient = useQueryClient();
  const isPostOrder = (mutation: { options: { scope?: { id: string } | undefined } }) =>
    mutation.options.scope?.id === postOrder.id;
  const moving = useIsMutating({ predicate: isPostOrder }) > 0;
  const { posts } = useSuspenseQuery(
    PostService.method.listPosts,
    {},
    { refetchOnWindowFocus: !moving },
  ).data;
  const admin = useSession().user?.admin ?? false;

  const setOrder = useMutation(PostService.method.setPostOrder, {
    scope: postOrder,
    onSettled: (_data, error) =>
      error !== null || queryClient.isMutating({ predicate: isPostOrder }) <= 1
        ? refreshDirectory(queryClient, "all")
        : undefined,
  });

  function move(index: number, by: -1 | 1) {
    const to = index + by;
    const post = posts[index];
    if (!post || to < 0 || to >= posts.length) {
      return;
    }
    const reordered = posts.filter((other) => other.id !== post.id);
    reordered.splice(to, 0, post);
    const numbered = reordered.map((post, order) => ({ ...post, order }));
    showUnsavedChange<ListPostsResponse>(queryClient, listQuery.queryKey, (old) => ({
      ...old,
      posts: numbered,
    }));
    void setOrder
      .mutateAsync({
        ids: reordered.map((post) => post.id),
        loadedIds: posts.map((post) => post.id),
      })
      .catch(() => undefined);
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
