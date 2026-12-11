/// <reference lib="dom" />
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import { addPasskey, useVirtualAuthenticator } from "../../helpers/passkeys";
import { csrfToken } from "../../helpers/rpc";
import type { APIResponse, Page } from "@playwright/test";
import { defined } from "../../helpers/defined";
import {
  createHash,
  createPrivateKey,
  createPublicKey,
  sign,
  verify,
} from "node:crypto";

/** What the sign-in page sends with a passkey: JSON and the session's CSRF token. */
async function signInHeaders(page: Page, baseUrl: string) {
  const token = await csrfToken(page.request, baseUrl);
  expect(token).not.toBe("");
  return { "Content-Type": "application/json", "X-CSRF-TOKEN": token };
}

async function createAssertion(
  page: Page,
  baseUrl: string,
  withoutVerification = false,
) {
  const headers = await signInHeaders(page, baseUrl);
  return page.getByRole("button", { name: "Sign in with a passkey" }).evaluate(
    async (_button, [headers, withoutVerification]) => {
      const decode = (value: string) =>
        Uint8Array.from(
          atob(value.replace(/-/g, "+").replace(/_/g, "/")),
          (c) => c.charCodeAt(0),
        );
      const encode = (value: ArrayBuffer) =>
        btoa(String.fromCharCode(...new Uint8Array(value)))
          .replace(/=/g, "")
          .replace(/\+/g, "-")
          .replace(/\//g, "_");
      const raw = (await (
        await fetch("/webauthn/authenticate/options", {
          method: "POST",
          headers,
        })
      ).json()) as Omit<
        PublicKeyCredentialRequestOptions,
        "challenge" | "allowCredentials"
      > & {
        challenge: string;
        allowCredentials?: { id: string; type: PublicKeyCredentialType }[];
      };
      const credential = (await navigator.credentials.get({
        publicKey: {
          ...raw,
          challenge: decode(raw.challenge),
          allowCredentials: (raw.allowCredentials ?? []).map((allowed) => ({
            ...allowed,
            id: decode(allowed.id),
          })),
          userVerification: withoutVerification ? "discouraged" : "required",
        },
      })) as PublicKeyCredential;
      const response = credential.response as AuthenticatorAssertionResponse;
      return {
        headers,
        flags: new DataView(response.authenticatorData).getUint8(32),
        body: {
          id: credential.id,
          rawId: encode(credential.rawId),
          response: {
            authenticatorData: encode(response.authenticatorData),
            clientDataJSON: encode(response.clientDataJSON),
            signature: encode(response.signature),
            userHandle: response.userHandle
              ? encode(response.userHandle)
              : undefined,
          },
          credType: credential.type,
          clientExtensionResults: credential.getClientExtensionResults(),
        },
      };
    },
    [headers, withoutVerification] as const,
  );
}

type Assertion = Awaited<ReturnType<typeof createAssertion>>;
interface ClientData {
  origin: string;
  challenge: string;
  type: string;
}

/** jhalpert adds a passkey and signs out, to sign in with it again. */
async function addPasskeyAndSignOut(page: Page, baseUrl: string) {
  await login(page, baseUrl, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${baseUrl}/me/security`);
  await addPasskey(page, "Adversarial device");
  await expect(
    page.getByRole("row", { name: /Adversarial device/ }),
  ).toBeVisible();
  await logout(page);
}

/**
 * Signs the changed data again with the virtual authenticator's actual key.
 * Otherwise a broken signature could mask missing protocol validation.
 */
async function signAgain(page: Page, assertion: Assertion) {
  const response = assertion.body.response;
  const authenticatorId = await useVirtualAuthenticator(page);
  const cdp = await page.context().newCDPSession(page);
  const { credentials } = await cdp.send("WebAuthn.getCredentials", {
    authenticatorId,
  });
  const credential = defined(
    credentials.find((candidate) =>
      Buffer.from(candidate.credentialId, "base64").equals(
        Buffer.from(assertion.body.rawId, "base64url"),
      ),
    ),
    "the passkey in the virtual authenticator",
  );
  const privateKey = createPrivateKey({
    key: Buffer.from(credential.privateKey, "base64"),
    format: "der",
    type: "pkcs8",
  });
  const signedData = Buffer.concat([
    Buffer.from(response.authenticatorData, "base64url"),
    createHash("sha256")
      .update(Buffer.from(response.clientDataJSON, "base64url"))
      .digest(),
  ]);
  const algorithm =
    privateKey.asymmetricKeyType === "ed25519" ||
    privateKey.asymmetricKeyType === "ed448"
      ? null
      : "sha256";
  const signature = sign(algorithm, signedData, privateKey);
  expect(
    verify(algorithm, signedData, createPublicKey(privateKey), signature),
  ).toBe(true);
  response.signature = signature.toString("base64url");
}

/** Changes the client data of the assertion, signed again. */
function changeClientData(change: (data: ClientData) => void) {
  return async (page: Page, assertion: Assertion) => {
    const response = assertion.body.response;
    const data = JSON.parse(
      Buffer.from(response.clientDataJSON, "base64url").toString(),
    ) as ClientData;
    change(data);
    response.clientDataJSON = Buffer.from(JSON.stringify(data)).toString(
      "base64url",
    );
    await signAgain(page, assertion);
  };
}

/** Flips the lowest bit of the byte at `index`, counted from the end when negative. */
function flipBit(base64url: string, index: number): string {
  const bytes = Buffer.from(base64url, "base64url");
  const at = index < 0 ? bytes.length + index : index;
  bytes.writeUInt8(bytes.readUInt8(at) ^ 1, at);
  return bytes.toString("base64url");
}

const invalidAssertions: {
  scenario: string;
  change: (page: Page, assertion: Assertion) => Promise<void>;
}[] = [
  {
    scenario: "wrong origin",
    change: changeClientData((data) => {
      data.origin = "https://evil.example";
    }),
  },
  {
    scenario: "wrong challenge",
    change: changeClientData((data) => {
      data.challenge = "wrong-challenge";
    }),
  },
  {
    scenario: "wrong ceremony type",
    change: changeClientData((data) => {
      data.type = "webauthn.create";
    }),
  },
  {
    scenario: "wrong user handle",
    change: (_page, { body: { response } }) => {
      response.userHandle = Buffer.alloc(32, 42).toString("base64url");
      return Promise.resolve();
    },
  },
  {
    scenario: "missing user handle",
    change: (_page, { body: { response } }) => {
      response.userHandle = undefined;
      return Promise.resolve();
    },
  },
  {
    scenario: "empty user handle",
    change: (_page, { body: { response } }) => {
      response.userHandle = "";
      return Promise.resolve();
    },
  },
  {
    scenario: "invalid signature",
    change: (_page, { body: { response } }) => {
      response.signature = flipBit(response.signature, -1);
      return Promise.resolve();
    },
  },
  {
    scenario: "wrong relying party hash",
    change: async (page, assertion) => {
      const response = assertion.body.response;
      response.authenticatorData = flipBit(response.authenticatorData, 0);
      await signAgain(page, assertion);
    },
  },
];

/** Gamma turned the assertion down, and the browser isn't signed in. */
async function expectSignInRejected(
  page: Page,
  baseUrl: string,
  result: APIResponse,
) {
  expect(result.status()).toBeLessThan(500);
  expect(await result.text()).not.toContain('"authenticated":true');
  await page.goto(baseUrl);
  await expect(page).toHaveURL(/\/login/);
  await expect(page.getByText("Hey, Big Tuna!")).toHaveCount(0);
}

for (const { scenario, change } of invalidAssertions) {
  test(`passkey sign-in rejects an assertion ${scenario}`, async ({
    page,
    gamma,
  }) => {
    await addPasskeyAndSignOut(page, gamma.url);
    const assertion = await createAssertion(page, gamma.url);
    await change(page, assertion);
    const result = await page.request.post(`${gamma.url}/login/webauthn`, {
      headers: assertion.headers,
      data: assertion.body,
      maxRedirects: 0,
    });
    // Turned down by the passkey check, with a valid CSRF token, so not as a forbidden request.
    expect(result.status()).toBe(401);
    await expectSignInRejected(page, gamma.url, result);
  });
}

test("passkey sign-in rejects an assertion without user verification", async ({
  page,
  gamma,
}) => {
  await addPasskeyAndSignOut(page, gamma.url);
  const authenticatorId = await useVirtualAuthenticator(page);
  const cdp = await page.context().newCDPSession(page);
  await cdp.send("WebAuthn.setUserVerified", {
    authenticatorId,
    isUserVerified: false,
  });
  const assertion = await createAssertion(page, gamma.url, true);
  expect(assertion.flags & 4).toBe(0);
  const result = await page.request.post(`${gamma.url}/login/webauthn`, {
    headers: assertion.headers,
    data: assertion.body,
    maxRedirects: 0,
  });
  expect(result.status()).toBe(401);
  await expectSignInRejected(page, gamma.url, result);
});

test("passkey sign-in rejects an assertion without CSRF", async ({
  page,
  gamma,
}) => {
  await addPasskeyAndSignOut(page, gamma.url);
  const assertion = await createAssertion(page, gamma.url);
  const result = await page.request.post(`${gamma.url}/login/webauthn`, {
    headers: { "Content-Type": "application/json" },
    data: assertion.body,
    maxRedirects: 0,
  });
  expect(result.status()).toBe(403);
  await expectSignInRejected(page, gamma.url, result);
});

test("a passkey assertion is bound to its browser session and cannot be replayed after successful sign-in", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await page.goto(`${gamma.url}/me/security`);
  await addPasskey(page, "Replay device");
  await expect(page.getByRole("row", { name: /Replay device/ })).toBeVisible();
  await logout(page);
  const assertion = await createAssertion(page, gamma.url);
  const context = await browser.newContext({ ignoreHTTPSErrors: true });
  try {
    const other = await context.newPage();
    await other.goto(`${gamma.url}/login`);
    const headers = await signInHeaders(other, gamma.url);
    const crossSession = await other.request.post(
      `${gamma.url}/login/webauthn`,
      { headers, data: assertion.body, maxRedirects: 0 },
    );
    expect(crossSession.status()).toBe(401);
    expect(await crossSession.text()).not.toContain('"authenticated":true');
    await other.goto(gamma.url);
    await expect(other).toHaveURL(/\/login/);

    const accepted = await page.request.post(`${gamma.url}/login/webauthn`, {
      headers: assertion.headers,
      data: assertion.body,
      maxRedirects: 0,
    });
    expect(accepted.status()).toBe(200);
    expect((await accepted.json()) as { authenticated: boolean }).toMatchObject(
      {
        authenticated: true,
      },
    );
    await page.goto(gamma.url);
    await expect(page.getByText("Hey, Big Tuna!")).toBeVisible();
    const replay = await page.request.post(`${gamma.url}/login/webauthn`, {
      headers: await signInHeaders(page, gamma.url),
      data: assertion.body,
      maxRedirects: 0,
    });
    expect(replay.status()).toBe(401);
    expect(await replay.text()).not.toContain('"authenticated":true');
  } finally {
    await context.close();
  }
});
