/**
 * When Gamma answers a page load with an error, such as 404, it adds the error to the page as meta
 * tags (see SpaShell.java). The error is shown instead of the page of that url, until the user
 * goes elsewhere.
 */
export interface ServerError {
  pathname: string;
  status: number;
  reason: string;
  kind: "not-found" | "no-access-to-client" | "error";
  message?: string | undefined;
}

function meta(name: string): string | undefined {
  return document.querySelector<HTMLMetaElement>(`meta[name="${name}"]`)?.content;
}

export const serverError: ServerError | undefined = (() => {
  const status = meta("gamma-error-status");
  if (!status) {
    return undefined;
  }
  const kind = meta("gamma-error-kind");
  return {
    pathname: window.location.pathname,
    status: Number(status),
    reason: meta("gamma-error-reason") ?? "Error",
    kind: kind === "not-found" || kind === "no-access-to-client" ? kind : "error",
    message: meta("gamma-error-message"),
  };
})();
