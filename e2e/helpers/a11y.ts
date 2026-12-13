import { expect, type Locator, type Page } from "@playwright/test";

export function articleByHeading(
  page: Page,
  heading: string | RegExp,
): Locator {
  return page.getByRole("article").filter({
    has: page.getByRole("heading", { level: 2, name: heading, exact: true }),
  });
}

export function personWithText(page: Page, text: string): Locator {
  return page
    .getByRole("list", { name: "People", exact: true })
    .getByRole("listitem")
    .filter({ hasText: text });
}

export function rowWithText(scope: Page | Locator, text: string): Locator {
  return scope.getByRole("row").filter({ hasText: text });
}

export async function formValuesOf(
  control: Locator,
): Promise<Record<string, string>> {
  interface FormControl {
    name: string;
    value: string;
    type: string;
    checked?: boolean;
    disabled?: boolean;
  }
  return control.evaluate((element: unknown) => {
    const form = (
      element as { form: { elements: ArrayLike<FormControl> } | null }
    ).form;
    if (!form) {
      throw new Error("The control does not belong to a form");
    }
    const values: Record<string, string> = {};
    for (const field of Array.from(form.elements)) {
      const unchecked =
        (field.type === "checkbox" || field.type === "radio") && !field.checked;
      const notSubmitted = ["button", "submit", "reset", "file"].includes(
        field.type,
      );
      if (!field.name || field.disabled || unchecked || notSubmitted) {
        continue;
      }
      if (!(field.name in values)) {
        values[field.name] = field.value;
      }
    }
    return values;
  });
}

export async function csrfTokenOf(control: Locator): Promise<string> {
  const token = (await formValuesOf(control))["_csrf"];
  if (!token) {
    throw new Error("The form has no CSRF token");
  }
  return token;
}

export async function chooseUser(combobox: Locator, nick: string) {
  await combobox.fill(nick);
  const page = combobox.page();
  const name = (await combobox.getAttribute("aria-label")) ?? "User";
  await page
    .getByRole("listbox", { name, exact: true })
    .getByRole("option")
    .filter({ has: page.getByText(nick, { exact: true }) })
    .click();
}

export async function pickUser(combobox: Locator, nick: string) {
  await chooseUser(combobox, nick);
  await expect(combobox).toHaveValue(nick);
}
