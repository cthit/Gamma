import type { Locator, Page } from "@playwright/test";

export function signal(): PromiseWithResolvers<void> {
  return Promise.withResolvers();
}

export async function holdCalls(
  page: Page,
  method: string,
): Promise<() => void> {
  const { promise: released, resolve: release } = signal();
  await page.route(`**/rpc/gamma.web.v1.${method}`, async (route) => {
    await released;
    await route.continue().catch(() => undefined);
  });
  return release;
}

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
