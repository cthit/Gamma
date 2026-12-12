import { useState } from "react";
import { GroupCover, PersonAvatar } from "@/components/directory-images";
import { Link } from "@tanstack/react-router";
import type { GroupMember } from "@/gen/gamma/web/v1/groups_pb";
import { groupAvatarUrl } from "@/lib/images";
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
  const src = groupAvatarUrl(groupId, avatarVersion);
  const [unavailable, setUnavailable] = useState<string>();
  return (
    <img
      src={unavailable === src ? "/img/itlogo.svg" : src}
      onError={() => {
        setUnavailable(src);
      }}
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
      className="grid grid-cols-[repeat(auto-fill,minmax(min(100%,15rem),1fr))] gap-x-3 gap-y-1"
    >
      {members.map((member) => (
        <li
          key={`${member.userId}-${member.postId}`}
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
            <span className="text-meta wrap-break-word">
              <Link
                to="/posts/$id"
                params={{ id: member.postId }}
                className="relative inline-flex min-h-6 items-center font-medium text-primary-text hover:underline"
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
