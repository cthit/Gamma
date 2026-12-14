import { expect, testWithMockGamma as test } from "../../helpers/test-fixtures";
import { login, logout } from "../../helpers/auth";
import { collectConsoleErrors } from "../../helpers/console-errors";
import { rpc, rpcErrorCode, rpcJson } from "../../helpers/rpc";

const DELETED_USER = "4fcf6566-45d8-4d5d-b7d4-4f6f52bb0ac2";
const UNKNOWN = "5c3a7a43-9d0f-4c43-bb3c-2f0d7c1b3e57";

test("pages of missing or forbidden things say so and log no errors", async ({
  page,
  gamma,
}) => {
  const errors = collectConsoleErrors(page);

  await login(
    page,
    gamma.url,
    gamma.adminCid ?? "",
    gamma.adminPassword ?? "",
    "admin",
  );

  await test.step("a user deleted after the list of users was shown", async () => {
    await page.goto(`${gamma.url}/users`);
    const link = page.getByRole("link", { name: "Kelly Kapoor", exact: true });
    await expect(link).toBeVisible();
    await rpcJson(page, gamma.url, "PeopleService/DeleteUser", {
      id: DELETED_USER,
    });
    await link.click();
    await expect(
      page.getByText(`User with the id: [${DELETED_USER}] was not found.`, {
        exact: true,
      }),
    ).toBeVisible();
    expect(errors).toEqual([]);
  });

  const changes: [method: string, body: object][] = [
    ["SetUserLocked", { id: DELETED_USER, locked: true }],
    ["ResetSignIn", { id: DELETED_USER }],
    [
      "UpdateUser",
      {
        id: DELETED_USER,
        nick: "Kelly",
        firstName: "Kelly",
        lastName: "Kapoor",
        email: "kkapoor@example.org",
        acceptanceYear: 2018,
        language: "EN",
      },
    ],
  ];
  for (const [method, body] of changes) {
    await test.step(`${method} for a user deleted in the meantime`, async () => {
      const response = await rpc(
        page,
        gamma.url,
        `PeopleService/${method}`,
        body,
      );
      expect(await rpcErrorCode(response)).toBe("not_found");
    });
  }

  for (const section of ["groups", "super-groups"]) {
    await page.goto(gamma.url + "/" + section + "/" + UNKNOWN);
    await expect(
      page.getByText("This group could not be found.", { exact: true }),
    ).toBeVisible();
    await expect(page.getByRole("main")).not.toContainText(UNKNOWN);
    expect(errors).toEqual([]);
  }

  const pages: [path: string, message: string][] = [
    [
      `/users/${DELETED_USER}`,
      `User with the id: [${DELETED_USER}] was not found.`,
    ],
    [`/users/${UNKNOWN}`, `User with the id: [${UNKNOWN}] was not found.`],
    [`/users/${UNKNOWN}/edit`, `User with the id: [${UNKNOWN}] was not found.`],
    ["/types/nosuchtype", "Super group type: [nosuchtype] was not found."],
    [`/posts/${UNKNOWN}`, `Post: [${UNKNOWN}] was not found.`],
    [`/clients/${UNKNOWN}`, `Client with the id: [${UNKNOWN}] was not found.`],
    [
      `/api-keys/${UNKNOWN}`,
      `Api key with the id: [${UNKNOWN}] was not found.`,
    ],
    ["/users/not-an-id", "User with the id: [not-an-id] was not found."],
    ["/users/%E6%97%A5%E6%9C%AC", "User with the id: [日本] was not found."],
  ];
  for (const [path, message] of pages) {
    await test.step(path, async () => {
      await page.goto(`${gamma.url}${path}`);
      await expect(page.getByText(message, { exact: true })).toBeVisible();
      expect(errors).toEqual([]);
    });
  }

  await test.step("a page that is not for members", async () => {
    await logout(page);
    await login(page, gamma.url, "jhalpert", "password1337", "Big Tuna");
    await page.goto(`${gamma.url}/api-keys/${UNKNOWN}`);
    await expect(page.getByText("403 - Unauthorized")).toBeVisible();
    await page.goto(`${gamma.url}/types/committee`);
    await expect(page.getByText("403 - Unauthorized")).toBeVisible();
    expect(errors).toEqual([]);
  });
});
