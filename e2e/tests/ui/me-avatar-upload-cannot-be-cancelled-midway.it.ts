import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { personWithText } from "../../helpers/a11y";
import { login } from "../../helpers/auth";

// An upload can't be called back once it is sent, so the dialog stays until it is done, instead
// of closing as if the avatar had not changed.

test("the new avatar dialog can't be cancelled while it uploads", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  const avatar = page.getByRole("img", { name: "Me avatar" });
  const original = (await avatar.getAttribute("src")) ?? "";
  const release: (() => void)[] = [];
  const sent = new Promise<void>((resolve) => {
    release.push(resolve);
  });
  await page.route("**/rpc/gamma.web.v1.MeService/SetAvatar", async (route) => {
    await sent;
    await route.continue();
  });

  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: Buffer.from(
      "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAQAAAC1HAwCAAAAC0lEQVR42mP8/x8AAwMCAO+a9l8AAAAASUVORK5CYII=",
      "base64",
    ),
  });
  const dialog = page.getByRole("dialog", { name: "Your new avatar" });
  await dialog
    .getByRole("button", { name: "Upload avatar", exact: true })
    .click();

  await expect(
    dialog.getByRole("button", { name: "Cancel", exact: true }),
  ).toBeDisabled();
  await page.keyboard.press("Escape");
  await expect(dialog).toBeVisible();

  for (const send of release) send();
  await expect(
    page.getByText("You have uploaded a new avatar", { exact: true }),
  ).toBeVisible();
  await expect(dialog).toBeHidden();
  await expect(avatar).not.toHaveAttribute("src", original);
  const updated = (await avatar.getAttribute("src")) ?? "";
  expect(updated).toMatch(/\?v=[a-f0-9]{16}$/);
  await page.goto(`${gamma.url}/users`);
  await expect(
    personWithText(page, "jhalpert").getByRole("presentation"),
  ).toHaveAttribute("src", updated);
});
