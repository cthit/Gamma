export function userAvatarUrl(userId: string, version: string) {
  return withVersion(`/images/user/avatar/${encodeURIComponent(userId)}`, version);
}

export function groupAvatarUrl(groupId: string, version: string, defaultVersion: string) {
  const source = version && version === defaultVersion ? "default" : encodeURIComponent(groupId);
  return withVersion(`/images/group/avatar/${source}`, version);
}

export function groupBannerUrl(groupId: string, version: string) {
  return withVersion(`/images/group/banner/${encodeURIComponent(groupId)}`, version);
}

function withVersion(url: string, version: string) {
  return version ? `${url}?v=${encodeURIComponent(version)}` : url;
}

export async function readImage(
  file: File,
  limitBytes: bigint,
): Promise<{ data: Uint8Array; tooLarge: false } | { tooLarge: true }> {
  if (BigInt(file.size) > limitBytes) {
    return { tooLarge: true };
  }
  return { data: new Uint8Array(await file.arrayBuffer()), tooLarge: false };
}
