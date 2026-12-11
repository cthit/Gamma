import type { Locator, Page } from "@playwright/test";

/** Holds every call of `method` until the returned function is called. */
export async function holdCalls(
  page: Page,
  method: string,
): Promise<() => void> {
  let release = () => {
    // Replaced below.
  };
  const released = new Promise<void>((resolve) => {
    release = resolve;
  });
  await page.route(`**/rpc/gamma.web.v1.${method}`, async (route) => {
    await released;
    await route.continue().catch(() => undefined);
  });
  return release;
}

/** Clicks where a control is, as a user would, also when it is disabled. */
export async function clickWithTheMouse(
  page: Page,
  control: Locator,
): Promise<void> {
  const box = await control.boundingBox();
  if (!box) {
    throw new Error("The control is not shown");
  }
  await page.mouse.click(box.x + box.width / 2, box.y + box.height / 2);
}
