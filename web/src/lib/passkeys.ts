import { CSRF_HEADER, getCsrfToken, loadPage, reloadForNewToken, samePath } from "@/lib/rpc";

const CSRF_REJECTED_HEADER = "X-Gamma-Csrf-Rejected";

function base64urlEncode(buffer: ArrayBuffer): string {
  const bytes = new Uint8Array(buffer);
  let binary = "";
  for (const byte of bytes) binary += String.fromCharCode(byte);
  return btoa(binary).replace(/=/g, "").replace(/\+/g, "-").replace(/\//g, "_");
}

function base64urlDecode(value: string): ArrayBuffer {
  const binary = atob(value.replace(/-/g, "+").replace(/_/g, "/"));
  const bytes = new Uint8Array(binary.length);
  for (let i = 0; i < binary.length; i++) bytes[i] = binary.charCodeAt(i);
  return bytes.buffer;
}

async function post<T>(url: string, body?: unknown): Promise<T> {
  const response = await fetch(url, {
    method: "POST",
    headers: { "Content-Type": "application/json", [CSRF_HEADER]: getCsrfToken() },
    body: body === undefined ? null : JSON.stringify(body),
    credentials: "same-origin",
  });
  if (response.redirected) {
    return loadPage(response.url);
  }
  if (response.status === 403 && response.headers.has(CSRF_REJECTED_HEADER)) {
    return reloadForNewToken(window.location.href);
  }
  if (!response.ok) {
    throw new Error(`The server answered ${response.status}`);
  }
  return (await response.json()) as T;
}

type CredentialDescriptor = { id: string } & Record<string, unknown>;

export async function signInWithPasskey(): Promise<string> {
  const options = await post<
    { challenge: string; allowCredentials?: CredentialDescriptor[] } & Record<string, unknown>
  >("/webauthn/authenticate/options");
  const credential = (await navigator.credentials.get({
    publicKey: {
      ...options,
      challenge: base64urlDecode(options.challenge),
      allowCredentials: (options.allowCredentials ?? []).map((allowed) => ({
        ...allowed,
        id: base64urlDecode(allowed.id),
      })),
    } as PublicKeyCredentialRequestOptions,
  })) as PublicKeyCredential | null;
  if (!credential) {
    throw new Error("No passkey was chosen");
  }
  const response = credential.response as AuthenticatorAssertionResponse;
  const result = await post<{ authenticated?: boolean; redirectUrl?: string }>("/login/webauthn", {
    id: credential.id,
    rawId: base64urlEncode(credential.rawId),
    response: {
      authenticatorData: base64urlEncode(response.authenticatorData),
      clientDataJSON: base64urlEncode(response.clientDataJSON),
      signature: base64urlEncode(response.signature),
      userHandle: response.userHandle ? base64urlEncode(response.userHandle) : undefined,
    },
    credType: credential.type,
    clientExtensionResults: credential.getClientExtensionResults(),
    authenticatorAttachment: credential.authenticatorAttachment,
  });
  if (!result.authenticated) {
    throw new Error("The passkey was not accepted");
  }
  return samePath(result.redirectUrl ?? "/") ?? "/";
}

export async function registerPasskey(label: string): Promise<void> {
  const options = await post<
    {
      challenge: string;
      user: { id: string } & Record<string, unknown>;
      excludeCredentials?: CredentialDescriptor[];
    } & Record<string, unknown>
  >("/webauthn/register/options");
  const credential = (await navigator.credentials.create({
    publicKey: {
      ...options,
      challenge: base64urlDecode(options.challenge),
      user: { ...options.user, id: base64urlDecode(options.user.id) },
      excludeCredentials: (options.excludeCredentials ?? []).map((excluded) => ({
        ...excluded,
        id: base64urlDecode(excluded.id),
      })),
    } as PublicKeyCredentialCreationOptions,
  })) as PublicKeyCredential | null;
  if (!credential) {
    throw new Error("No passkey was created");
  }
  const response = credential.response as AuthenticatorAttestationResponse;
  const result = await post<{ success?: boolean }>("/webauthn/register", {
    publicKey: {
      credential: {
        id: credential.id,
        rawId: base64urlEncode(credential.rawId),
        response: {
          attestationObject: base64urlEncode(response.attestationObject),
          clientDataJSON: base64urlEncode(response.clientDataJSON),
          transports: "getTransports" in response ? response.getTransports() : [],
        },
        type: credential.type,
        clientExtensionResults: credential.getClientExtensionResults(),
        authenticatorAttachment: credential.authenticatorAttachment,
      },
      label,
    },
  });
  if (!result.success) {
    throw new Error("The passkey could not be added");
  }
}

export function describePasskeyError(error: unknown): string {
  const name = error instanceof DOMException ? error.name : undefined;
  if (name === "NotAllowedError") {
    return "The passkey prompt was closed or timed out. Try again.";
  }
  if (name === "InvalidStateError") {
    return "That passkey has already been added.";
  }
  return "That didn't work. Try again.";
}

export function passkeysSupported(): boolean {
  return typeof window !== "undefined" && "PublicKeyCredential" in window;
}
