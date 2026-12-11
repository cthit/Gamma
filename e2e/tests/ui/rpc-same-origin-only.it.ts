import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { callHeaders, csrfToken, rpcErrorCode } from "../../helpers/rpc";

const GET_ME = "/rpc/gamma.web.v1.MeService/GetMe";

test("another site can't call the API with a signed in user's session, nor read it", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  // A page on another site, in the same browser as the signed in user.
  const evil = "https://evil.example";
  await page.route(`${evil}/**`, (route) =>
    route.fulfill({
      contentType: "text/html",
      body: "<!doctype html><title>Evil</title>",
    }),
  );
  await page.goto(`${evil}/`);

  const outcome = await page.evaluate(async (url) => {
    const attempts: { call?: string; simple?: string } = {};
    // A call like the web interface makes: the browser asks first, and Gamma allows no other site.
    try {
      const response = await fetch(url, {
        method: "POST",
        credentials: "include",
        headers: {
          "Content-Type": "application/json",
          "Connect-Protocol-Version": "1",
        },
        body: "{}",
      });
      attempts.call = `read ${response.status}`;
    } catch {
      attempts.call = "blocked";
    }
    // A request a browser sends without asking: Gamma turns it away, and its answer can't be read.
    try {
      const response = await fetch(url, {
        method: "POST",
        mode: "no-cors",
        credentials: "include",
        headers: { "Content-Type": "text/plain" },
        body: "{}",
      });
      attempts.simple = response.type;
    } catch {
      attempts.simple = "blocked";
    }
    return attempts;
  }, `${gamma.url}${GET_ME}`);

  expect(outcome.call).toBe("blocked");
  expect(["opaque", "blocked"]).toContain(outcome.simple);
});

test("calls from anywhere but Gamma's own pages are turned away", async ({
  page,
  browser,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const csrf = await csrfToken(page.request, gamma.url);
  const call = (headers: Record<string, string>) =>
    page.request.post(`${gamma.url}${GET_ME}`, {
      headers: { ...callHeaders(gamma.url), "X-CSRF-TOKEN": csrf, ...headers },
      data: "{}",
      maxRedirects: 0,
    });

  // The same call as the web interface makes works, with the session cookie.
  expect((await call({})).status()).toBe(200);

  // Another site, another subdomain, or no browser at all.
  for (const headers of [
    { Origin: "https://evil.example", "Sec-Fetch-Site": "cross-site" },
    { Origin: "https://other.chalmers.it", "Sec-Fetch-Site": "same-site" },
    { "Sec-Fetch-Site": "none" },
    { Origin: "" },
  ]) {
    const response = await call(headers);
    expect(response.status(), JSON.stringify(headers)).toBe(403);
    expect(await rpcErrorCode(response)).toBe("permission_denied");
    expect(response.headers()["access-control-allow-origin"]).toBeUndefined();
  }

  // Gamma answers no CORS preflight, so browsers never let another site make the call.
  const preflight = await page.request.fetch(`${gamma.url}${GET_ME}`, {
    method: "OPTIONS",
    headers: {
      Origin: "https://evil.example",
      "Access-Control-Request-Method": "POST",
      "Access-Control-Request-Headers": "connect-protocol-version,content-type",
    },
    maxRedirects: 0,
  });
  expect(preflight.headers()["access-control-allow-origin"]).toBeUndefined();
  expect(
    preflight.headers()["access-control-allow-credentials"],
  ).toBeUndefined();

  // Without the session cookie, the call is no one's.
  const other = await browser.newContext({ ignoreHTTPSErrors: true });
  const anonymous = await other.request.post(`${gamma.url}${GET_ME}`, {
    headers: callHeaders(gamma.url),
    data: "{}",
    maxRedirects: 0,
  });
  expect(await rpcErrorCode(anonymous)).toBe("unauthenticated");
  await other.close();
});

test("an encoded path of a call is checked like any other call", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const csrf = await csrfToken(page.request, gamma.url);

  // Gamma decodes these to /rpc/ before its security rules and the API see them.
  for (const path of [
    "/%72pc/gamma.web.v1.MeService/GetMe",
    "/rp%63/gamma.web.v1.SessionService/GetSession",
    "/%72pc/gamma.web.v1.SessionService/GetSession",
  ]) {
    const fromElsewhere = await page.request.post(`${gamma.url}${path}`, {
      headers: {
        ...callHeaders(gamma.url),
        Origin: "https://evil.example",
        "Sec-Fetch-Site": "cross-site",
        "X-CSRF-TOKEN": csrf,
      },
      data: "{}",
      maxRedirects: 0,
    });
    expect(fromElsewhere.status(), path).toBe(403);
    expect(await rpcErrorCode(fromElsewhere)).toBe("permission_denied");
    expect(fromElsewhere.headers()["cross-origin-resource-policy"]).toBe(
      "same-origin",
    );

    // Gamma's own pages never encode a call's path, so it isn't served even from them.
    const fromGamma = await page.request.post(`${gamma.url}${path}`, {
      headers: { ...callHeaders(gamma.url), "X-CSRF-TOKEN": csrf },
      data: "{}",
      maxRedirects: 0,
    });
    expect(fromGamma.status(), path).toBe(404);
    expect(await fromGamma.text()).not.toContain("csrfToken");
  }

  // Neither is an encoded path of another API a page.
  const api = await page.request.get(`${gamma.url}/%61pi/does-not-exist`, {
    headers: { Accept: "text/html" },
    maxRedirects: 0,
  });
  expect(api.status()).not.toBe(200);
});

test("a sign-in step that a call names is only followed on Gamma itself", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  const otherSite: string[] = [];
  await page.context().route("*://evil.example/**", (route) => {
    otherSite.push(route.request().url());
    return route.fulfill({
      contentType: "text/html",
      body: "<!doctype html><title>Evil</title>",
    });
  });

  // Paths that the browser resolves to //evil.example, which followed in turn is another site.
  for (const location of ["/.//evil.example/", "/%2e//evil.example/"]) {
    // Gamma never names such a step. A call that did leads home instead.
    await page.route(
      `**${GET_ME}`,
      (route) =>
        route.fulfill({
          status: 401,
          contentType: "application/json",
          body: JSON.stringify({
            code: "unauthenticated",
            message: "Continue on another page",
            details: [
              { type: "gamma.web.v1.Redirect", value: redirect(location) },
            ],
          }),
        }),
      { times: 1 },
    );
    const home = page.waitForResponse(
      (response) => response.url().endsWith(GET_ME) && response.ok(),
    );
    await page.goto(`${gamma.url}/`);
    await home;
    await expect(page).toHaveURL(`${gamma.url}/`);
  }
  expect(otherSite).toEqual([]);
});

test("a sign-in step whose path has a control character leads home, as Gamma would never name it", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  // Gamma refuses every control character in the paths it names (Character.isISOControl), the
  // C1 ones from U+0080 to U+009F too. A path with one leads home instead of to that path.
  for (const location of ["/me/security\u0085", "/me/security\u009f"]) {
    await page.route(
      `**${GET_ME}`,
      (route) =>
        route.fulfill({
          status: 401,
          contentType: "application/json",
          body: JSON.stringify({
            code: "unauthenticated",
            message: "Continue on another page",
            details: [
              {
                type: "gamma.web.v1.Redirect",
                value: redirect(location),
              },
            ],
          }),
        }),
      { times: 1 },
    );
    const home = page.waitForResponse(
      (response) => response.url().endsWith(GET_ME) && response.ok(),
    );
    await page.goto(`${gamma.url}/`);
    await home;
    await expect(page).toHaveURL(`${gamma.url}/`);
  }
});

/** A Redirect detail (errors.proto) to `location`, as Connect sends it: protobuf in base64. */
function redirect(location: string): string {
  const bytes = Buffer.from(location);
  return Buffer.concat([Buffer.from([0x0a, bytes.length]), bytes])
    .toString("base64")
    .replace(/=+$/, "");
}
