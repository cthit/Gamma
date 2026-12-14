export function changeEmailHref(token: string): string {
  return `/register?${new URLSearchParams({ token, "change-email": "" })}`;
}
