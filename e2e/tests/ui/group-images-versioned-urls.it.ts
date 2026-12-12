import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";

const digitGroupId = "047ac437-a789-4cc5-bb6e-ba50efd7c509";
const digitSuperGroupId = "aed27030-ad90-4526-855c-1e909b1dcecb";

const onePixelPng = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

test("groups share one default avatar until a group uploads its own", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/groups`);
  const main = page.getByRole("main");
  await expect(
    main.getByRole("link", { name: "digIT", exact: true }),
  ).toBeVisible();
  const avatars = main.getByRole("presentation");
  const sources = await avatars.evaluateAll((elements) =>
    elements
      .filter((element) => element instanceof HTMLImageElement)
      .map((image) => image.src),
  );
  expect(sources.length).toBeGreaterThan(1);
  expect(new Set(sources).size).toBe(1);
  const shared = new URL(sources[0] ?? "");
  expect(shared.pathname).toBe("/images/group/avatar/default");
  expect(shared.search).toMatch(/^\?v=[0-9a-f]{16}$/);
  await expect
    .poll(() =>
      page.evaluate(
        (url) => performance.getEntriesByName(url, "resource").length,
        shared.href,
      ),
    )
    .toBe(1);
  const response = await page.request.get(shared.href);
  expect(response.headers()["cache-control"]).toContain("immutable");
  expect(response.headers()["etag"]).toBe(`"${shared.searchParams.get("v")}"`);
  const original = await page.request.get(
    `${gamma.url}/images/group/avatar/${digitGroupId}`,
  );
  expect(await response.body()).toEqual(await original.body());

  await page.goto(`${gamma.url}/groups/${digitGroupId}`);
  const avatar = main.getByRole("img", { name: "Group avatar", exact: true });
  const fallback = shared.pathname + shared.search;
  await expect(avatar).toHaveAttribute("src", fallback);
  await main.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: onePixelPng,
  });
  await main.getByRole("button", { name: "Upload avatar" }).click();
  await expect(avatar).toHaveAttribute(
    "src",
    new RegExp(`^/images/group/avatar/${digitGroupId}\\?v=[0-9a-f]{16}$`),
  );
  await main.getByRole("button", { name: "Remove avatar" }).click();
  await page
    .getByRole("alertdialog")
    .getByRole("button", { name: "Remove", exact: true })
    .click();
  await expect(avatar).toHaveAttribute("src", fallback);
});

test("given a group banner when a new one is uploaded then its url gets a new version and caching follows the version", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  await page.goto(`${gamma.url}/groups/${digitGroupId}`, { timeout: 30000 });
  const banner = page.getByRole("img", { name: "Group banner", exact: true });
  await expect(banner).toBeVisible({ timeout: 10000 });

  const versionedUrl = new RegExp(
    `^/images/group/banner/${digitGroupId}\\?v=([0-9a-f]{16})$`,
  );
  const oldSrc = (await banner.getAttribute("src")) ?? "";
  const oldVersion = versionedUrl.exec(oldSrc)?.[1];
  expect(oldVersion, `banner src ${oldSrc}`).toBeTruthy();

  await page.reload();
  await expect(banner).toHaveAttribute("src", oldSrc);

  const versioned = await page.request.get(`${gamma.url}${oldSrc}`);
  expect(versioned.status()).toBe(200);
  expect(versioned.headers()["cache-control"]).toContain("immutable");
  expect(versioned.headers()["etag"]).toBe(`"${oldVersion}"`);

  const unversionedUrl = `${gamma.url}/images/group/banner/${digitGroupId}`;
  const unversioned = await page.request.get(unversionedUrl);
  expect(unversioned.status()).toBe(200);
  expect(unversioned.headers()["cache-control"]).toContain("no-cache");
  expect(unversioned.headers()["etag"]).toBe(`"${oldVersion}"`);
  const revalidated = await page.request.get(unversionedUrl, {
    headers: { "If-None-Match": `"${oldVersion}"` },
  });
  expect(revalidated.status()).toBe(304);

  await page.getByLabel("Choose a new banner", { exact: true }).setInputFiles({
    name: "banner.png",
    mimeType: "image/png",
    buffer: onePixelPng,
  });
  await page.getByRole("button", { name: "Upload banner" }).click();

  await expect(banner).not.toHaveAttribute("src", oldSrc, { timeout: 10000 });
  const newSrc = (await banner.getAttribute("src")) ?? "";
  const newVersion = versionedUrl.exec(newSrc)?.[1];
  expect(newVersion, `banner src ${newSrc}`).toBeTruthy();
  expect(newVersion).not.toBe(oldVersion);

  const newImage = await page.request.get(`${gamma.url}${newSrc}`);
  expect(newImage.status()).toBe(200);
  expect(Buffer.from(await newImage.body())).toEqual(onePixelPng);

  const afterUpload = await page.request.get(unversionedUrl, {
    headers: { "If-None-Match": `"${oldVersion}"` },
  });
  expect(afterUpload.status()).toBe(200);
  expect(afterUpload.headers()["etag"]).toBe(`"${newVersion}"`);

  await page.reload();
  await expect(banner).toHaveAttribute("src", newSrc);

  const superGroupAvatar = await page.request.get(
    `${gamma.url}/images/super-group/avatar/${digitSuperGroupId}`,
  );
  expect(superGroupAvatar.headers()["cache-control"]).toBe("no-store");
});

test("given a signed in user when viewing their avatar then its url is versioned", async ({
  page,
  gamma,
}) => {
  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  await expect(
    page.getByRole("img", { name: "Me avatar", exact: true }),
  ).toHaveAttribute(
    "src",
    /^\/images\/user\/avatar\/[0-9a-f-]{36}\?v=[0-9a-f]{16}$/,
  );
});
