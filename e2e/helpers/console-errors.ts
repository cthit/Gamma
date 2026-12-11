import type { Page } from "@playwright/test";

/**
 * Collects what the pages of `page` log as errors, and the errors they leave uncaught. The
 * browser's own line for each failed request ("Failed to load resource") is left out: an answer
 * such as 404 is how Gamma says that something was not found, and the page shows it.
 */
export function collectConsoleErrors(page: Page): string[] {
  const errors: string[] = [];
  page.on("console", (message) => {
    if (
      message.type() === "error" &&
      !message.text().startsWith("Failed to load resource:")
    ) {
      errors.push(message.text());
    }
  });
  page.on("pageerror", (error) => errors.push(`Uncaught: ${error.message}`));
  return errors;
}
