import assert from "node:assert/strict";
import { test } from "node:test";
import { Linter } from "eslint";
import tseslint from "typescript-eslint";
import { restrictedBut } from "./eslint.config.js";

const linter = new Linter();
const config = [
  {
    files: ["**/*.tsx"],
    languageOptions: { parser: tseslint.parser },
    rules: { "no-restricted-syntax": restrictedBut() },
  },
];

function refused(code) {
  return linter
    .verify(code, config, { filename: "src/routes/example.tsx" })
    .map((message) => message.message);
}

const namedOnly = /Name a method of the API as Service\.method\.name/;
const secret = /holds a secret/;

test("a method that holds a secret is refused outside the secret helpers", () => {
  assert.match(refused("useMutation(ClientsService.method.resetClientSecret);").join(), secret);
  assert.deepEqual(refused("useSecretMutation(ClientsService.method.resetClientSecret);"), []);
  assert.deepEqual(refused("useMutation(ClientsService.method.deleteClient);"), []);
  assert.match(
    refused("loadStep(q, load, RegistrationService.method.getEmailConfirmation, {});").join(),
    secret,
  );
});

test("a method is never named by computed access, which lint can't read", () => {
  for (const code of [
    'useMutation(ClientsService["method"].resetClientSecret);',
    "useMutation(ClientsService[`method`].resetClientSecret);",
    'useMutation(ClientsService.method["resetClientSecret"]);',
    "useMutation(ClientsService.method[name]);",
    "useMutation(ClientsService[key].resetClientSecret);",
    'useMutation(service["method"].resetClientSecret);',
    'useMutation(service["methods"][0]);',
  ]) {
    assert.match(refused(code).join("\n"), namedOnly, code);
  }
});

test("a service's methods are never taken as a whole", () => {
  assert.match(refused("const methods = ClientsService.method;").join(), namedOnly);
  assert.match(refused("const { method } = ClientsService;").join(), namedOnly);
});

const returnsNothing = /A route that spreads secretRoute returns nothing from its loader/;

test("the loader of a secret route returns nothing, which the router would keep", () => {
  for (const code of [
    "createFileRoute('/x')({ ...secretRoute, loader: async () => { const a = await f(); return a; } });",
    "createFileRoute('/x')({ ...secretRoute, loader: async () => { if (x) { return { token }; } } });",
    "createFileRoute('/x')({ ...secretRoute, loader: () => loadSecretStep(q, l, S.method.getX, {}) });",
    "createFileRoute('/x')({ ...secretRoute, loader: async () => { await g(() => token); } });",
    "createFileRoute('/x')({ ...secretRoute, loader });",
    "createFileRoute('/x')({ ...secretRoute, loader: load });",
    "createFileRoute('/x')({ ...secretRoute, beforeLoad: () => ({ token }) });",
    "createFileRoute('/x')({ ...secretRoute, async loader() { return token; } });",
  ]) {
    assert.match(refused(code).join("\n"), returnsNothing, code);
  }
  assert.deepEqual(
    refused(
      "createFileRoute('/x')({ ...secretRoute, loader: async () => { redirectIfMoved(await f()); return; } });",
    ),
    [],
  );
  assert.deepEqual(refused("createFileRoute('/x')({ loader: async () => { return a; } });"), []);
});

test("addresses and credentials stay behind the shared reveal controls", () => {
  for (const code of ['<input type="password" />', '<Input type="password" />']) {
    assert.match(refused(code).join(), /PasswordInput/);
  }
  for (const code of [
    "<span>{user.email}</span>",
    "<>{email}</>",
    "<div>{owner.emailAddress}</div>",
    "<button aria-label={`Remove ${email}`} />",
    "<span title={client.ownerEmail} />",
  ]) {
    assert.match(refused(code).join(), /PrivateEmail/);
  }
  for (const code of [
    '<EmailInput type="email" />',
    '<Input type="email" />',
    "<PasswordInput />",
    "<PrivateEmail email={account.email} />",
    "<Field error={errors.email} />",
  ]) {
    assert.deepEqual(refused(code), []);
  }
});

test("sign-in codes and credentials stay hidden until requested", () => {
  for (const code of [
    '<Input name="code" />',
    '<textarea name="recoveryKey" />',
    "<QrCode code={setup.qrCode} />",
    "<CopyableId value={client.clientSecret} />",
    "<code>{setup.secret}</code>",
    "<p>{recoveryKey}</p>",
    "<span title={client.secret} />",
    "<CopyButton value={credentials.token} />",
    "<div>{credentials.token}</div>",
  ]) {
    assert.match(refused(code).join(), /OneTimeCodeInput|AuthenticatorQrCode|PrivateCode/);
  }
  for (const code of [
    '<PrivateCode label="API key" value={credentials.token} />',
    "<AuthenticatorQrCode code={setup.qrCode} />",
    "<CopyableId value={account.id} />",
    '<input type="hidden" name="token" value={token} />',
  ]) {
    assert.deepEqual(refused(code), []);
  }
});

test("destructive confirmations use an in-app dialog", () => {
  assert.match(refused('window.confirm("Delete?")').join(), /ConfirmButton/);
  assert.match(refused('confirm("Delete?")').join(), /ConfirmButton/);
  assert.deepEqual(refused('<ConfirmButton title="Delete?" />'), []);
});
