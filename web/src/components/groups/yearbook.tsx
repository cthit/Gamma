import type { PostGroup } from "./posts";
import { GroupCover, PersonAvatar } from "@/components/directory-images";
import { Link } from "@tanstack/react-router";
import type { GroupMember } from "@/gen/gamma/web/v1/groups_pb";
import { cn } from "@/lib/utils";

export const fadedImage = "grayscale-[0.85] sepia-[0.3] contrast-[0.95]";

export function GroupBanner({
  groupId,
  bannerVersion,
  old,
  lazy,
  className,
}: {
  groupId: string;
  bannerVersion: string;
  old?: boolean | undefined;
  lazy?: boolean | undefined;
  className?: string;
}) {
  return (
    <GroupCover
      id={groupId}
      version={bannerVersion}
      lazy={lazy ?? false}
      className={cn(
        "aspect-[3/1] w-full rounded-lg border sm:aspect-[5/1]",
        old && fadedImage,
        className,
      )}
    />
  );
}

export function MemberGrid({
  members,
  labelledBy,
}: {
  members: PostGroup<GroupMember>[];
  labelledBy?: string;
}) {
  return (
    <ul
      aria-labelledby={labelledBy}
      className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,15rem),1fr))] gap-x-3 gap-y-1"
    >
      {members.map(({ id, first: member, posts }) => (
        <li
          key={id}
          className="group relative flex min-w-0 items-center gap-3 rounded-md p-2 transition-colors duration-150 hover:bg-hover"
        >
          <PersonAvatar
            id={member.userId}
            version={member.avatarVersion}
            name={[member.firstName, member.lastName].join(" ")}
            size={40}
            lazy
          />
          <div className="grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)]">
            <Link
              to="/users/$id"
              params={{ id: member.userId }}
              className="max-w-full justify-self-start font-semibold wrap-break-word group-hover:text-primary-text after:absolute after:inset-0 after:content-['']"
            >
              {member.nick}
            </Link>
            <span className="text-meta wrap-break-word text-muted-foreground">
              {member.firstName} {member.lastName}
            </span>
            <PostLinks posts={posts} />
          </div>
        </li>
      ))}
    </ul>
  );
}

type Post = Pick<GroupMember, "postId" | "postName" | "unofficialPostName">;

export function PostLinks({ posts }: { posts: readonly Post[] }) {
  return posts.map((post) => (
    <span key={post.postId} className="text-meta wrap-break-word">
      <Link
        to="/posts/$id"
        params={{ id: post.postId }}
        className="relative inline-flex min-h-6 max-w-full items-center font-medium text-primary-text hover:underline"
      >
        {post.postName}
      </Link>
      {post.unofficialPostName ? (
        <span className="ml-1.5 text-muted-foreground [overflow-wrap:anywhere]">
          {post.unofficialPostName}
        </span>
      ) : null}
    </span>
  ));
}
