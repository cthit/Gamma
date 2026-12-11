/** The link that asks for the email again, to change it. */
export function changeEmailHref(token: string): string {
  return `/register?${new URLSearchParams({ token, "change-email": "" })}`;
}
