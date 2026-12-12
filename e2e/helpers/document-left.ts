import type { Page } from "@playwright/test";

export async function leaveDocument(page: Page): Promise<void> {
  await page.evaluate(() => {
    const browser = globalThis as unknown as {
      dispatchEvent: (event: unknown) => boolean;
      PageTransitionEvent: new (
        type: string,
        init: { persisted: boolean },
      ) => unknown;
    };
    browser.dispatchEvent(
      new browser.PageTransitionEvent("pagehide", { persisted: true }),
    );
  });
}
