/** Image urls carry the image's version, so that Gamma can let browsers cache them for a year. */
export function userAvatarUrl(userId: string, version?: string) {
  return withVersion(`/images/user/avatar/${encodeURIComponent(userId)}`, version);
}

export function groupAvatarUrl(groupId: string, version?: string) {
  return withVersion(`/images/group/avatar/${encodeURIComponent(groupId)}`, version);
}

export function groupBannerUrl(groupId: string, version?: string) {
  return withVersion(`/images/group/banner/${encodeURIComponent(groupId)}`, version);
}

export function superGroupAvatarUrl(superGroupId: string) {
  return `/images/super-group/avatar/${encodeURIComponent(superGroupId)}`;
}

export function superGroupBannerUrl(superGroupId: string) {
  return `/images/super-group/banner/${encodeURIComponent(superGroupId)}`;
}

function withVersion(url: string, version?: string) {
  return version ? `${url}?v=${encodeURIComponent(version)}` : url;
}

/** Reads a chosen file for an upload, checking the limit Gamma reports in the session. */
export async function readImage(
  file: File,
  limitBytes: bigint,
): Promise<{ data: Uint8Array; tooLarge: false } | { tooLarge: true }> {
  if (BigInt(file.size) > limitBytes) {
    return { tooLarge: true };
  }
  return { data: new Uint8Array(await file.arrayBuffer()), tooLarge: false };
}
