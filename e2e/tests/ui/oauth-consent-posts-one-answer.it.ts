import { signal } from "../../helpers/hold-calls";
import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import {
  authorizeClientWithPkce,
  createUserClientViaUi,
  exchangeCode,
} from "../../helpers/oauth";
import { defined } from "../../helpers/defined";
import { uniqueLabel } from "../../helpers/strings";

test("the consent page posts one answer: once Authorize is clicked, Deny and Authorize are both disabled, also when Gamma takes long to answer", async ({
  page,
  gamma,
  request,
}) => {
  await login(page, gamma.url, "mscott", "password1337", "Boss");
  const client = await createUserClientViaUi(
    page,
    gamma.url,
    uniqueLabel("Scott app"),
  );
  await logout(page);
  await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");

  await page.addInitScript(() => {
    const setTimeoutOfPage = window.setTimeout.bind(window);
    window.setTimeout = ((handler: TimerHandler, timeout?: number) =>
      setTimeoutOfPage(
        handler,
        timeout === 10_000 ? 500 : timeout,
      )) as typeof window.setTimeout;
  });

  const isAnswer = (url: URL) => url.pathname === "/oauth2/authorize";
  let answers = 0;
  page.on("request", (sent) => {
    if (sent.method() === "POST" && isAnswer(new URL(sent.url()))) {
      answers++;
    }
  });

  const grant = await authorizeClientWithPkce(
    page,
    gamma.url,
    client.clientId,
    client.redirectUri,
    {
      consent: "required",
      beforeAuthorize: async () => {
        const { promise: looked, resolve: release } = signal();
        await page.route(isAnswer, async (route) => {
          if (route.request().method() === "POST") {
            await looked;
          }
          await route.continue();
        });

        const deny = page.getByRole("button", { name: "Deny" });
        const authorize = page.getByRole("button", { name: "Authorize" });
        const shown = new Map<string, PageState>();
        const { promise: reported, resolve: bothReported } = signal();
        await page.exposeFunction(
          "reportPage",
          (when: string, state: PageState) => {
            shown.set(when, state);
            if (shown.size === 2) {
              bothReported();
            }
          },
        );
        const buttons = await Promise.all(
          [deny, authorize].map(async (button) =>
            defined(await button.elementHandle(), "the answer on the page"),
          ),
        );
        await page.evaluate(([denyButton, authorizeButton]) => {
          const { reportPage } = window as unknown as {
            reportPage: (when: string, state: PageState) => void;
          };
          const state = (): PageState => ({
            deny: (denyButton as HTMLButtonElement).disabled,
            authorize: (authorizeButton as HTMLButtonElement).disabled,
            reload: document.body.textContent.includes("Reload page"),
          });
          window.addEventListener(
            "submit",
            () => {
              setTimeout(() => {
                reportPage("soon", state());
              });
              setTimeout(() => {
                reportPage("later", state());
              }, 1500);
            },
            { once: true },
          );
        }, buttons);
        const denyBox = defined(await deny.boundingBox(), "Deny on the screen");

        const clicked = authorize.click();
        await reported;
        expect(Object.fromEntries(shown)).toEqual({
          soon: { deny: true, authorize: true, reload: false },
          later: { deny: true, authorize: true, reload: true },
        });
        await page.mouse.click(
          denyBox.x + denyBox.width / 2,
          denyBox.y + denyBox.height / 2,
        );

        release();
        await clicked;
        await page.waitForURL("**/oauth2/callback**", { timeout: 15000 });
        await page.unroute(isAnswer);
      },
    },
  );

  expect(answers).toBe(1);
  expect((await exchangeCode(request, gamma.url, client, grant)).status()).toBe(
    200,
  );
});

interface PageState {
  deny: boolean;
  authorize: boolean;
  reload: boolean;
}
