import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login } from "../../helpers/auth";

// The new avatar dialog shows the chosen image decoded into memory, which the browser only frees
// when the page closes it. An image that is decoded after the dialog closed is closed as well.

/**
 * Counts the images that pages decode and close, and holds each decode until
 * `window.releaseDecodes()` is called.
 */
const countImages = `
  window.images = { decoded: 0, closed: 0 };
  let release;
  const released = new Promise((resolve) => { release = resolve; });
  window.releaseDecodes = () => release();
  const decode = window.createImageBitmap.bind(window);
  window.createImageBitmap = async (...args) => {
    const image = await decode(...args);
    await released;
    window.images.decoded++;
    return image;
  };
  const close = ImageBitmap.prototype.close;
  ImageBitmap.prototype.close = function () {
    window.images.closed++;
    return close.call(this);
  };
`;

// A 1x1 PNG that the browser decodes: Chromium refuses a PNG whose chunk checksums are wrong,
// which the server's image reader does not check.
const onePixelPng = Buffer.from(
  "iVBORw0KGgoAAAANSUhEUgAAAAEAAAABCAYAAAAfFcSJAAAADUlEQVR42mP8z8BQDwAEhQGAhKmMIQAAAABJRU5ErkJggg==",
  "base64",
);

interface Counted {
  decoded: number;
  closed: number;
}

test("an avatar decoded after its dialog was cancelled is closed", async ({
  page,
  gamma,
}) => {
  await page.addInitScript({ content: countImages });
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  await page.getByLabel("Choose a new avatar", { exact: true }).setInputFiles({
    name: "avatar.png",
    mimeType: "image/png",
    buffer: onePixelPng,
  });
  const dialog = page.getByRole("dialog", { name: "Your new avatar" });
  await dialog.getByRole("button", { name: "Cancel", exact: true }).click();
  await expect(dialog).toBeHidden();

  // The image is decoded only now, after the preview is gone.
  await page.evaluate("window.releaseDecodes()");
  await expect
    .poll(() => page.evaluate<Counted>("window.images"))
    .toEqual({ decoded: 1, closed: 1 });
});
