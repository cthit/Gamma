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
