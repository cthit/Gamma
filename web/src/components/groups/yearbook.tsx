import { Link } from "@tanstack/react-router";
import type { GroupMember } from "@/gen/gamma/web/v1/groups_pb";
import { groupAvatarUrl, groupBannerUrl, userAvatarUrl } from "@/lib/images";
import { cn } from "@/lib/utils";

/** Groups of the past (alumni) are shown faded. */
export const fadedImage = "grayscale-[0.85] sepia-[0.3] contrast-[0.95]";

/** A group's banner, as wide as its column. */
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
    <img
      src={groupBannerUrl(groupId, bannerVersion)}
      alt=""
      width={1600}
      height={400}
      loading={lazy ? "lazy" : undefined}
      decoding="async"
      className={cn(
        "aspect-[5/2] w-full rounded-lg border bg-muted object-cover sm:aspect-[4/1]",
        old && fadedImage,
        className,
      )}
    />
  );
}

/** A group's round avatar. `size` is in pixels. */
export function GroupAvatar({
  groupId,
  avatarVersion,
  size,
  lazy,
  className,
}: {
  groupId: string;
  avatarVersion: string;
  size: 40 | 56;
  lazy?: boolean | undefined;
  className?: string;
}) {
  return (
    <img
      src={groupAvatarUrl(groupId, avatarVersion)}
      alt=""
      width={size}
      height={size}
      loading={lazy ? "lazy" : undefined}
      decoding="async"
      className={cn(
        "shrink-0 rounded-full border bg-muted object-cover",
        size === 56 ? "size-14" : "size-10",
        className,
      )}
    />
  );
}

/** The people of a group: their faces, nicks, names, posts and unofficial post names. */
export function MemberGrid({
  members,
  labelledBy,
}: {
  members: GroupMember[];
  labelledBy?: string;
}) {
  return (
    <ul
      aria-labelledby={labelledBy}
      className="grid grid-cols-1 gap-x-4 gap-y-1 sm:grid-cols-2 lg:grid-cols-3"
    >
      {members.map((member) => (
        <li
          key={`${member.userId}-${member.postId}`}
          className="flex min-w-0 items-center gap-3 rounded-md p-2 transition-colors duration-150 hover:bg-hover"
        >
          <img
            src={userAvatarUrl(member.userId, member.avatarVersion)}
            alt=""
            width={48}
            height={48}
            loading="lazy"
            className="size-12 shrink-0 rounded-full bg-muted object-cover"
          />
          <div className="grid min-w-0">
            <Link
              to="/users/$id"
              params={{ id: member.userId }}
              className="max-w-full justify-self-start truncate font-semibold hover:text-primary-text hover:underline"
            >
              {member.nick}
            </Link>
            <span className="truncate text-meta text-muted-foreground">
              {member.firstName} {member.lastName}
            </span>
            <span className="text-meta break-words">
              <Link
                to="/posts/$id"
                params={{ id: member.postId }}
                className="font-medium text-primary-text hover:underline"
              >
                {member.postName}
              </Link>
              {member.unofficialPostName ? (
                <span className="ml-1.5 text-muted-foreground [overflow-wrap:anywhere]">
                  {member.unofficialPostName}
                </span>
              ) : null}
            </span>
          </div>
        </li>
      ))}
    </ul>
  );
}
