import { signal } from "../../helpers/hold-calls";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";
import { rowWithText } from "../../helpers/a11y";

test("the boxes of the GDPR checklist can't be changed while it saves", async ({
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
  await page.goto(`${gamma.url}/gdpr`);
  const tuna = rowWithText(page, "Big Tuna").getByRole("checkbox");
  const pam = rowWithText(page, "Pam-Pam").getByRole("checkbox");
  await expect(tuna).toBeEnabled();
  const tunaWasTrained = await tuna.isChecked();
  const pamWasTrained = await pam.isChecked();

  const { promise: saveStarted, resolve: saving } = signal();
  const { promise: through, resolve: letThrough } = signal();
  await page.route(
    (url) => url.pathname.endsWith(".GdprTrainingService/ChangeGdprTrained"),
    async (route) => {
      saving();
      await through;
      await route.continue();
    },
  );

  await tuna.setChecked(!tunaWasTrained);
  await page.getByRole("button", { name: "Save" }).click();
  await saveStarted;
  await expect(pam).toBeDisabled();
  await expect(tuna).toBeDisabled();

  letThrough();
  await expect(page.getByText("Saved who is GDPR trained.")).toBeVisible();
  await expect(pam).toBeEnabled();
  await expect(tuna).toBeChecked({ checked: !tunaWasTrained });
  await expect(pam).toBeChecked({ checked: pamWasTrained });
});

test("the GDPR checklist shows what was saved when it can't load the list again", async ({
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
  await page.goto(`${gamma.url}/gdpr`);
  const tuna = rowWithText(page, "Big Tuna").getByRole("checkbox");
  await expect(tuna).toBeEnabled();
  const tunaWasTrained = await tuna.isChecked();

  await page.route(
    (url) => url.pathname.endsWith(".GdprTrainingService/ListGdprTrained"),
    (route) => route.abort(),
    { times: 1 },
  );
  await tuna.setChecked(!tunaWasTrained);
  await page.getByRole("button", { name: "Save" }).click();
  await expect(page.getByText("Saved who is GDPR trained.")).toBeVisible();
  await expect(tuna).toBeEnabled();
  await expect(tuna).toBeChecked({ checked: !tunaWasTrained });

  await tuna.setChecked(tunaWasTrained);
  const [saved] = await Promise.all([
    page.waitForResponse((response) =>
      response.url().endsWith(".GdprTrainingService/ChangeGdprTrained"),
    ),
    page.getByRole("button", { name: "Save" }).click(),
  ]);
  expect(saved.ok()).toBe(true);
  await expect(tuna).toBeChecked({ checked: tunaWasTrained });
});
