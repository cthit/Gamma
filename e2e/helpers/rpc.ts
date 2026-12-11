import type { APIRequestContext, APIResponse, Page } from "@playwright/test";

/**
 * Calls a method of the web interface's API (see /proto) as the browser of `page`, with its
 * cookies and CSRF token, using the JSON form of the Connect protocol. Use it to check what the
 * server allows, beyond what the web interface offers.
 *
 * `method` is "<Service>/<Method>" of package gamma.web.v1, such as "SessionService/GetSession".
 * The body uses the JSON names of the fields, in lower camel case.
 */
export async function rpc(
  page: Page,
  baseUrl: string,
  method: string,
  body: object = {},
  options: { csrf?: boolean; headers?: Record<string, string> } = {},
): Promise<APIResponse> {
  return rpcWith(page.request, baseUrl, method, body, options);
}

export async function rpcWith(
  request: APIRequestContext,
  baseUrl: string,
  method: string,
  body: object = {},
  options: { csrf?: boolean; headers?: Record<string, string> } = {},
): Promise<APIResponse> {
  const headers: Record<string, string> = {
    ...callHeaders(baseUrl),
    ...options.headers,
  };
  if (options.csrf !== false) {
    headers["X-CSRF-TOKEN"] = await csrfToken(request, baseUrl);
  }
  return request.post(`${baseUrl}/rpc/gamma.web.v1.${method}`, {
    headers,
    data: JSON.stringify(body),
    maxRedirects: 0,
  });
}

/**
 * What a browser sends with a call from one of Gamma's pages. Gamma turns away calls without them,
 * so that no other site can call its API (see RpcOriginFilter).
 */
export function callHeaders(baseUrl: string): Record<string, string> {
  return {
    "Content-Type": "application/json",
    "Connect-Protocol-Version": "1",
    Origin: new URL(baseUrl).origin,
    "Sec-Fetch-Site": "same-origin",
  };
}

/** Calls a method and returns its JSON response, failing on an error. */
export async function rpcJson<T = Record<string, unknown>>(
  page: Page,
  baseUrl: string,
  method: string,
  body: object = {},
): Promise<T> {
  const response = await rpc(page, baseUrl, method, body);
  if (!response.ok()) {
    throw new Error(
      `${method} failed with ${response.status()}: ${await response.text()}`,
    );
  }
  return (await response.json()) as T;
}

/** The Connect error code of a failed call, such as "permission_denied". */
export async function rpcErrorCode(
  response: APIResponse,
): Promise<string | undefined> {
  if (response.ok()) return undefined;
  try {
    return ((await response.json()) as { code?: string }).code;
  } catch {
    return undefined;
  }
}

/** The CSRF token of the session of `request`, for posts outside the web interface's API. */
export async function csrfToken(
  request: APIRequestContext,
  baseUrl: string,
): Promise<string> {
  const response = await request.post(
    `${baseUrl}/rpc/gamma.web.v1.SessionService/GetSession`,
    {
      headers: callHeaders(baseUrl),
      data: "{}",
    },
  );
  const session = (await response.json()) as { csrfToken?: string };
  return session.csrfToken ?? "";
}

/**
 * Where a failed call sends the browser: the location of its Redirect detail (errors.proto), such
 * as a sign-in step.
 */
export async function rpcRedirect(
  response: APIResponse,
): Promise<string | undefined> {
  if (response.ok()) return undefined;
  const body = (await response.json()) as {
    details?: { type?: string; value?: string }[];
  };
  const detail = body.details?.find((d) => d.type === "gamma.web.v1.Redirect");
  if (!detail?.value) return undefined;
  // The message has one field: 1 (location), a string shorter than 128 bytes.
  const bytes = Buffer.from(detail.value, "base64");
  return bytes.subarray(2, 2 + bytes.readUInt8(1)).toString("utf8");
}

/** A Connect error that tells the page to load `location`, as Gamma answers for a sign-in step. */
export function redirectAnswer(location: string): string {
  // gamma.web.v1.Redirect { location = 1 }
  const bytes = Buffer.from(location, "utf8");
  const detail = Buffer.concat([Buffer.from([0x0a, bytes.length]), bytes]);
  return JSON.stringify({
    code: "unauthenticated",
    message: "Continue on another page",
    details: [
      { type: "gamma.web.v1.Redirect", value: detail.toString("base64") },
    ],
  });
}
