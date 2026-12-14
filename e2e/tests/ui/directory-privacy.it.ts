import { uploadAvatar } from "../../helpers/avatar";
import { articleByHeading, personWithText } from "../../helpers/a11y";
import { login, logout } from "../../helpers/auth";
import { adminCredentials } from "../../helpers/gamma";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";

test("the directory and search reuse the versioned profile avatar", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
  await uploadAvatar(page);
  const own = await page
    .getByRole("img", { name: "Me avatar" })
    .getAttribute("src");
  await logout(page);
  await login(page, gamma.url, "dschrute", "password1337", "Assistant Manager");
  await page.goto(`${gamma.url}/users`);
  const person = personWithText(page, "jhalpert");
  const avatar = person.getByRole("presentation");
  await expect(avatar).toHaveAttribute(
    "src",
    /^\/images\/user\/avatar\/[a-f0-9-]+\?v=[a-f0-9]{16}$/,
  );
  const url = (await avatar.getAttribute("src")) ?? "";
  expect(url).toBe(own);
  const response = await page.request.get(gamma.url + url);
  expect(response.headers()["cache-control"]).toContain("immutable");
  expect(response.headers()["etag"]).toBe(`"${url.split("?v=")[1]}"`);
  await person.getByRole("link").first().click();
  await expect(
    page.getByRole("heading", { name: "Big Tuna", exact: true }),
  ).toBeVisible();
  await page.keyboard.press("ControlOrMeta+k");
  await page
    .getByRole("combobox", { name: "Search everywhere" })
    .fill("jhalpert");
  await expect(
    page
      .getByRole("option", { name: /Jim Halpert/ })
      .first()
      .getByRole("presentation"),
  ).toHaveAttribute("src", url);
});

test("admin addresses are private and cancelling recovery does not reset anything", async ({
  page,
  gamma,
}) => {
  await page.clock.install();
  const admin = adminCredentials(gamma);
  await login(page, gamma.url, admin.cid, admin.password, "admin");
  await page.goto(`${gamma.url}/users`);
  await personWithText(page, "jhalpert").getByRole("link").first().click();
  const details = articleByHeading(page, "User details");
  const address = details.getByText("jhalpert@example.org", { exact: true });
  await expect(address).toHaveCSS("filter", /blur/);
  await details.getByRole("button", { name: "Show email" }).click();
  await expect(address).toHaveCSS("filter", "none");
  await address.focus();
  await page.keyboard.press("Escape");
  await expect(address).toHaveCSS("filter", /blur/);
  const revealAddress = details.getByRole("button", { name: "Show email" });
  await expect(revealAddress).toBeFocused();
  await revealAddress.click();
  await details.getByRole("button", { name: "Hide email" }).click();
  await expect(address).toHaveCSS("filter", /blur/);
  await revealAddress.click();
  await page.clock.fastForward(15_000);
  await expect(address).toHaveCSS("filter", /blur/);
  await details.getByRole("button", { name: "Show email" }).click();
  const resets: string[] = [];
  page.on("request", (request) => {
    if (request.url().endsWith(".PeopleService/ResetSignIn")) {
      resets.push(request.url());
    }
  });
  await page
    .getByRole("button", { name: "Reset sign-in", exact: true })
    .click();
  const dialog = page.getByRole("alertdialog", {
    name: /Reset sign-in for .*Jim/,
  });
  await expect(dialog).toContainText("Verify their identity");
  await expect(dialog).toContainText("15 minutes");
  await dialog.getByRole("button", { name: "Cancel" }).click();
  await expect(dialog).toBeHidden();
  await expect(address).toHaveCSS("filter", /blur/);
  expect(resets).toHaveLength(0);
  await details.getByRole("button", { name: "Edit user" }).click();
  const field = page.getByLabel("Email", { exact: true });
  await expect(field).toHaveCSS("-webkit-text-security", "disc");
  await page.getByRole("button", { name: "Show email" }).click();
  await expect(field).toHaveCSS("-webkit-text-security", "none");
  await field.press("Escape");
  await expect(field).toBeFocused();
  await expect(field).toHaveCSS("-webkit-text-security", "disc");
  await page.getByRole("button", { name: "Show email" }).click();
  await page.getByLabel("Nick", { exact: true }).focus();
  await expect(field).toHaveCSS("-webkit-text-security", "disc");
});

test("sign-in details are hidden again after focus leaves or the reveal times out", async ({
  page,
  gamma,
}) => {
  await page.clock.install();
  await page.goto(gamma.url + "/login");
  const password = page.getByLabel("Password", { exact: true });
  await password.fill("not-a-credential");
  await expect(password).toHaveAttribute("type", "password");
  const reveal = page.getByRole("button", {
    name: "Show password",
    exact: true,
  });
  await reveal.click();
  await expect(password).toHaveAttribute("type", "text");
  await password.focus();
  await password.press("Home");
  await password.press("Shift+ArrowRight");
  await password.press("Escape");
  await expect(password).toBeFocused();
  await expect(password).toHaveAttribute("type", "password");
  await password.press("Backspace");
  await expect(password).toHaveValue("ot-a-credential");
  await reveal.click();
  await page.getByLabel("Cid or email", { exact: true }).focus();
  await expect(password).toHaveAttribute("type", "password");
  await reveal.click();
  await page.clock.fastForward(15_000);
  await expect(password).toHaveAttribute("type", "password");
});
