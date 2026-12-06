import { expect, type Page } from "@playwright/test";

/**
 * Opens the new group form without a year. The form fills in the next name
 * and year for the super group it starts with (group-years.js); this waits for
 * that suggestion and then picks no year, so tests that type a name of their
 * own get exactly that name.
 */
export async function openCreateGroupForm(page: Page, baseUrl: string) {
  await Promise.all([
    page.waitForResponse(
      (response) =>
        response.url().includes("/groups/create/suggestion") &&
        response.status() === 200,
    ),
    page.goto(`${baseUrl}/groups/create`, { timeout: 30000 }),
  ]);
  const years = page.getByRole("group", { name: "Year", exact: true });
  await years.getByText("None", { exact: true }).click();
  await expect(
    years.getByRole("radio", { name: "None", exact: true }),
  ).toBeChecked();
}
