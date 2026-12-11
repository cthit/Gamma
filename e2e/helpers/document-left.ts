import type { Page } from "@playwright/test";

/**
 * Sends `pagehide`, as a browser does as it leaves the document and keeps it in its back-forward
 * cache. Playwright's Chromium runs without that cache (--disable-back-forward-cache), so the test
 * sends the event that the browser would send; the document stays, as a kept one does.
 */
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
