import { createContext, use, useMemo, useState, type ReactNode } from "react";
import { groupAvatarUrl, groupBannerUrl, userAvatarUrl } from "@/lib/images";
import { useSession } from "@/lib/session";
import { cn } from "@/lib/utils";

const ImageDefaultsContext = createContext({ userAvatar: "", groupAvatar: "", groupBanner: "" });

export function DirectoryImages({ children }: { children: ReactNode }) {
  const { defaultUserAvatarVersion, defaultGroupAvatarVersion, defaultGroupBannerVersion } =
    useSession();
  const defaults = useMemo(
    () => ({
      userAvatar: defaultUserAvatarVersion,
      groupAvatar: defaultGroupAvatarVersion,
      groupBanner: defaultGroupBannerVersion,
    }),
    [defaultUserAvatarVersion, defaultGroupAvatarVersion, defaultGroupBannerVersion],
  );
  return <ImageDefaultsContext value={defaults}>{children}</ImageDefaultsContext>;
}

const tones = [
  "bg-[#d9f0e9] text-[#12634e] dark:bg-[#17403a] dark:text-[#94e6ce]",
  "bg-[#e4e6f9] text-[#4c4a8f] dark:bg-[#313152] dark:text-[#c7c9fa]",
  "bg-[#f6e8d4] text-[#865027] dark:bg-[#463224] dark:text-[#efca9b]",
  "bg-[#d8edf8] text-[#185a7b] dark:bg-[#173b51] dark:text-[#9cd8f7]",
  "bg-[#f7e3ea] text-[#8e3f5d] dark:bg-[#482936] dark:text-[#ffc0d4]",
  "bg-[#e6efd3] text-[#456326] dark:bg-[#314426] dark:text-[#cde9a4]",
];

function tone(id: string) {
  return tones[parseInt(id.slice(0, 8), 16) % tones.length] ?? tones[0];
}

function initials(name: string) {
  const words = name.trim().split(/\s+/);
  const first = Array.from(words[0] ?? "")[0] ?? "";
  const last = words.length > 1 ? (Array.from(words.at(-1) ?? "")[0] ?? "") : "";
  return (first + last).toUpperCase();
}

export function PersonAvatar({
  id,
  version,
  name,
  size,
  className,
  lazy = false,
}: {
  id: string;
  version: string;
  name: string;
  size: 32 | 40 | 48 | 80;
  className?: string;
  lazy?: boolean;
}) {
  const { userAvatar } = use(ImageDefaultsContext);
  const src = userAvatarUrl(id, version);
  const [unavailable, setUnavailable] = useState<string>();
  const frame = cn(
    "shrink-0 rounded-full object-cover",
    {
      32: "size-8 text-xs",
      40: "size-10 text-sm",
      48: "size-12 text-base",
      80: "size-16 text-xl sm:size-20 sm:text-2xl",
    }[size],
    className,
  );
  if ((version && version === userAvatar) || unavailable === src) {
    return (
      <span
        aria-hidden
        className={cn(
          frame,
          "grid place-items-center font-semibold tracking-tight select-none",
          tone(id),
        )}
      >
        {initials(name)}
      </span>
    );
  }
  return (
    <img
      key={src}
      src={src}
      alt=""
      width={size}
      height={size}
      loading={lazy ? "lazy" : undefined}
      className={cn("bg-muted", frame)}
      onError={() => {
        setUnavailable(src);
      }}
    />
  );
}

export function GroupAvatar({
  groupId,
  avatarVersion,
  size,
  lazy,
  className,
}: {
  groupId: string;
  avatarVersion: string;
  size: 32 | 40 | 56;
  lazy?: boolean | undefined;
  className?: string;
}) {
  const { groupAvatar } = use(ImageDefaultsContext);
  const src = groupAvatarUrl(groupId, avatarVersion, groupAvatar);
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
        "shrink-0 rounded-full bg-muted object-cover",
        { 32: "size-8", 40: "size-10 border", 56: "size-14 border" }[size],
        className,
      )}
    />
  );
}

export function GroupCover({
  id,
  version,
  className,
  lazy = false,
}: {
  id: string;
  version: string;
  className: string;
  lazy?: boolean;
}) {
  const { groupBanner } = use(ImageDefaultsContext);
  const src = groupBannerUrl(id, version);
  const [unavailable, setUnavailable] = useState<string>();
  if ((version && version === groupBanner) || unavailable === src) {
    return (
      <div aria-hidden className={cn("relative overflow-hidden", tone(id), className)}>
        <svg
          viewBox="0 0 480 144"
          preserveAspectRatio="xMidYMid slice"
          className="absolute inset-0 size-full"
          focusable="false"
        >
          <circle cx="356" cy="53" r="28" fill="currentColor" opacity=".22" />
          <path d="M0 64 Q90 24 226 92 T480 55 V144 H0Z" fill="currentColor" opacity=".15" />
          <path d="M0 126 Q102 136 235 74 T480 108 V144 H0Z" fill="currentColor" opacity=".19" />
          <path d="M0 107 Q95 47 211 102 T480 78 V144 H0Z" fill="currentColor" opacity=".22" />
        </svg>
      </div>
    );
  }
  return (
    <img
      key={src}
      src={src}
      alt=""
      width={1600}
      height={400}
      loading={lazy ? "lazy" : undefined}
      decoding="async"
      className={cn("bg-muted object-cover", className)}
      onError={() => {
        setUnavailable(src);
      }}
    />
  );
}
