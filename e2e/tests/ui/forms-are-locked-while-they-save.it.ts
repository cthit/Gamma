import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { articleByHeading, pickUser } from "../../helpers/a11y";
import { adminCredentials } from "../../helpers/gamma";
import { clickWithTheMouse, holdCalls } from "../../helpers/hold-calls";

// A form saves what it holds when it is submitted. Anything changed in it while it saves would be
// left unsaved without a word, and closing it would leave the save without its form, so from the
// submit until the save is done, every control of the form is disabled: its fields, its pickers,
// its buttons, and its Cancel, also when that is a link.

const DIGIT_2025_ID = "047ac437-a789-4cc5-bb6e-ba50efd7c509";

test("the edit form of a group can't be changed or cancelled while it saves", async ({
  page,
  gamma,
}) => {
  const { cid, password } = adminCredentials(gamma);
  await login(page, gamma.url, cid, password, "admin");
  await page.goto(`${gamma.url}/groups/${DIGIT_2025_ID}`);
  await articleByHeading(page, "Group details")
    .getByRole("button", { name: "Edit", exact: true })
    .click();
  const form = articleByHeading(page, "Edit group details");
  const prettyName = form.getByLabel("Pretty name", { exact: true });
  await prettyName.fill("digIT 25 renamed");
  const removeTuna = form.getByRole("button", {
    name: "Delete Big Tuna",
    exact: true,
  });
  await expect(removeTuna).toBeEnabled();
  // A new member, picked with the user picker.
  await form.getByRole("button", { name: "Add member", exact: true }).click();
  const newMember = form.getByRole("combobox", { name: "User", exact: true });
  await pickUser(newMember, "admin");

  const release = await holdCalls(page, "GroupsService/UpdateGroup");
  await form.getByRole("button", { name: "Save", exact: true }).click();

  for (const control of [
    prettyName,
    form.getByLabel("Name", { exact: true }),
    form.getByRole("radio").first(),
    form.getByRole("combobox", { name: "Super group", exact: true }),
    form.getByRole("combobox", { name: "Post", exact: true }).first(),
    newMember,
    removeTuna,
    form.getByRole("button", { name: "Cancel", exact: true }),
    form.getByRole("button", { name: "Save", exact: true }),
  ]) {
    await expect(control).toBeDisabled();
  }
  // A click on Cancel does nothing meanwhile.
  await clickWithTheMouse(
    page,
    form.getByRole("button", { name: "Cancel", exact: true }),
  );
  await expect(form).toBeVisible();
  await expect(removeTuna).toBeVisible();

  release();
  // The save is done, and the form is closed.
  await expect(form).toHaveCount(0);
  await expect(articleByHeading(page, "Group details")).toBeVisible();
});

test("a step of changing how a user signs in can't be changed or left by its link while it saves", async ({
  page,
  gamma,
}) => {
  await login(page, gamma.url, "pbeesly", "password1337", "Pam-Pam");
  await page.goto(`${gamma.url}/me/security`);
  await page
    .getByRole("button", { name: "Turn off email recovery", exact: true })
    .click();
  const key = (
    await page.getByLabel("Your recovery key", { exact: true }).innerText()
  ).trim();
  await page.getByRole("link", { name: "I have saved it" }).click();
  const field = page.getByLabel("Recovery key", { exact: true });
  await field.fill(key);

  const release = await holdCalls(
    page,
    "SignInMethodsService/ConfirmRecoveryKey",
  );
  await page.getByRole("button", { name: "Confirm", exact: true }).click();

  const showAgain = page.getByRole("link", { name: "Show the key again" });
  await expect(field).toBeDisabled();
  await expect(
    page.getByRole("button", { name: "Confirm", exact: true }),
  ).toBeDisabled();
  await expect(showAgain).toBeDisabled();
  // The link goes nowhere meanwhile.
  const url = page.url();
  await clickWithTheMouse(page, showAgain);
  await page.evaluate(
    () => new Promise((resolve) => window.setTimeout(resolve, 500)),
  );
  expect(page.url()).toBe(url);
  await expect(field).toHaveValue(key);

  release();
  await expect(page).toHaveURL(/\/me\/security(\?|$)/);
  await expect(page.getByText(/Email recovery is off\. Keep/)).toBeVisible();
});
