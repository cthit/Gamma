import { expect, type CDPSession, type Page } from "@playwright/test";
import { defined } from "./defined";

const authenticators = new WeakMap<
  Page,
  { cdp: CDPSession; authenticatorId: string }
>();

export async function useVirtualAuthenticator(page: Page): Promise<string> {
  const existing = authenticators.get(page);
  if (existing) {
    return existing.authenticatorId;
  }

  const cdp = await page.context().newCDPSession(page);
  await cdp.send("WebAuthn.enable");
  return addAuthenticator(page, cdp);
}

export async function useAnotherVirtualAuthenticator(
  page: Page,
): Promise<void> {
  const existing = authenticators.get(page);
  if (!existing) {
    await useVirtualAuthenticator(page);
    return;
  }
  await existing.cdp.send("WebAuthn.removeVirtualAuthenticator", {
    authenticatorId: existing.authenticatorId,
  });
  await addAuthenticator(page, existing.cdp);
}

async function addAuthenticator(page: Page, cdp: CDPSession): Promise<string> {
  const { authenticatorId } = await cdp.send(
    "WebAuthn.addVirtualAuthenticator",
    {
      options: {
        protocol: "ctap2",
        transport: "internal",
        hasResidentKey: true,
        hasUserVerification: true,
        isUserVerified: true,
        automaticPresenceSimulation: true,
      },
    },
  );
  authenticators.set(page, { cdp, authenticatorId });
  return authenticatorId;
}

export async function signInWithPasskey(page: Page): Promise<void> {
  await useVirtualAuthenticator(page);
  await Promise.all([
    page.waitForURL(
      (url) => url.pathname !== "/login" && url.pathname !== "/login/confirm",
      { timeout: 15000 },
    ),
    page.getByRole("button", { name: "Sign in with a passkey" }).click(),
  ]);
}

export async function addPasskey(page: Page, name: string): Promise<void> {
  await useVirtualAuthenticator(page);
  await page
    .getByLabel(/Name of the (new )?passkey/, { exact: true })
    .fill(name);
  const button = page.getByRole("button", { name: "Add a passkey" });
  // When the passkey replaces the password, the button asks in a dialog first.
  const replacesPassword =
    (await button.getAttribute("aria-haspopup")) === "dialog";
  if (replacesPassword) {
    await button.click();
    await Promise.all([
      page.waitForURL((url) => url.pathname === "/login/confirm", {
        timeout: 15000,
      }),
      page.getByRole("button", { name: "Continue and add passkey" }).click(),
    ]);
    await signInWithPasskey(page);
  } else {
    await button.click();
  }
}

async function credentialsOf(cdp: CDPSession, authenticatorId: string) {
  return (await cdp.send("WebAuthn.getCredentials", { authenticatorId }))
    .credentials;
}

type Credentials = Awaited<ReturnType<typeof credentialsOf>>;

const savedPasskeys = new Map<string, Credentials>();

function passkeyKey(baseUrl: string, username: string): string {
  return `${new URL(baseUrl).origin}|${username.toLowerCase()}`;
}

async function rememberPasskeys(
  page: Page,
  baseUrl: string,
  username: string,
): Promise<void> {
  const authenticator = authenticators.get(page);
  if (!authenticator) return;
  savedPasskeys.set(
    passkeyKey(baseUrl, username),
    await credentialsOf(authenticator.cdp, authenticator.authenticatorId),
  );
}

export async function signInWithSavedPasskey(
  page: Page,
  baseUrl: string,
  username: string,
): Promise<boolean> {
  const saved = savedPasskeys.get(passkeyKey(baseUrl, username));
  if (!saved || saved.length === 0) return false;

  await useVirtualAuthenticator(page);
  const authenticator = defined(
    authenticators.get(page),
    "the virtual authenticator",
  );
  const existing = await credentialsOf(
    authenticator.cdp,
    authenticator.authenticatorId,
  );
  for (const credential of saved) {
    if (!existing.some((e) => e.credentialId === credential.credentialId)) {
      await authenticator.cdp.send("WebAuthn.addCredential", {
        authenticatorId: authenticator.authenticatorId,
        credential,
      });
    }
  }

  await page.goto(`${baseUrl}/login`, { timeout: 60000 });
  await signInWithPasskey(page);
  return true;
}

export async function finishAdminSignIn(
  page: Page,
  baseUrl?: string,
  username?: string,
): Promise<void> {
  await expect(page).toHaveURL(/\/login\/confirm/);
  await useVirtualAuthenticator(page);

  const addPasskeyHeading = page.getByRole("heading", {
    name: "Add a passkey to continue",
  });
  // The page shows one of the two once its data has loaded.
  await expect(
    addPasskeyHeading
      .or(page.getByRole("button", { name: "Sign in with a passkey" }))
      .first(),
  ).toBeVisible({ timeout: 15000 });
  if (await addPasskeyHeading.isVisible()) {
    await page.getByLabel("Name of the passkey", { exact: true }).fill("E2E");
    await page.getByRole("button", { name: "Add a passkey" }).click();
    await expect(
      page.getByRole("button", { name: "Sign in with a passkey" }),
    ).toBeVisible({ timeout: 15000 });
    await signInWithPasskey(page);
    if (baseUrl && username) {
      await rememberPasskeys(page, baseUrl, username);
    }
  } else {
    await signInWithPasskey(page);
  }
}
