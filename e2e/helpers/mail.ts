import { execFile } from "node:child_process";
import { setTimeout as delay } from "node:timers/promises";
import { promisify } from "node:util";
import type { StartedTestContainer } from "testcontainers";

const execFileAsync = promisify(execFile);
type GotifyContainer = Pick<StartedTestContainer, "getId">;
type MailPath = "/register" | "/forgot-password/finalize" | "/me/confirm-email";

function unquoteGoString(quoted: string): string {
  const bytes: number[] = [];
  const escapes = new Map([
    ["a", 7],
    ["b", 8],
    ["f", 12],
    ["n", 10],
    ["r", 13],
    ["t", 9],
    ["v", 11],
    ['"', 34],
    ["\\", 92],
  ]);
  for (let i = 1; i < quoted.length - 1; i++) {
    const codePoint = quoted.codePointAt(i) ?? 0;
    if (quoted.charAt(i) !== "\\") {
      bytes.push(...Buffer.from(String.fromCodePoint(codePoint)));
      if (codePoint > 0xffff) i++;
      continue;
    }
    const escape = quoted.charAt(++i);
    const escaped = escapes.get(escape);
    if (escaped !== undefined) {
      bytes.push(escaped);
    } else if (escape === "x" || escape === "u" || escape === "U") {
      const length = escape === "x" ? 2 : escape === "u" ? 4 : 8;
      const digits = quoted.slice(i + 1, i + 1 + length);
      if (digits.length !== length || !/^[\da-f]+$/i.test(digits)) {
        throw new Error("Invalid hexadecimal escape in Gotify mail log");
      }
      const value = Number.parseInt(digits, 16);
      if (escape === "x") bytes.push(value);
      else bytes.push(...Buffer.from(String.fromCodePoint(value)));
      i += length;
    } else if (/[0-7]/.test(escape)) {
      const digits = quoted.slice(i, i + 3);
      if (!/^[0-7]{3}$/.test(digits) || Number.parseInt(digits, 8) > 255) {
        throw new Error("Invalid octal escape in Gotify mail log");
      }
      bytes.push(Number.parseInt(digits, 8));
      i += 2;
    } else {
      throw new Error("Unknown escape in Gotify mail log");
    }
  }
  return Buffer.from(bytes).toString("utf8");
}

interface MailRecord {
  to?: string;
  subject?: string;
  body?: string;
}

function mailRecords(logs: string): MailRecord[] | undefined {
  const marker = /Sending mail:\s*gotify\.Mail\{/g;
  const records: MailRecord[] = [];
  while (marker.exec(logs) !== null) {
    const start = marker.lastIndex;
    let depth = 1;
    let quoted = false;
    let escaped = false;
    let end = start;
    for (; end < logs.length && depth > 0; end++) {
      const character = logs[end];
      if (quoted) {
        if (escaped) escaped = false;
        else if (character === "\\") escaped = true;
        else if (character === '"') quoted = false;
      } else if (character === '"') quoted = true;
      else if (character === "{") depth++;
      else if (character === "}") depth--;
    }
    if (depth !== 0) return undefined;
    const record = logs.slice(start, end - 1);
    marker.lastIndex = end;
    const fields: MailRecord = {};
    for (const [, name, value = ""] of record.matchAll(
      /\b(\w+):\s*("(?:[^"\\]|\\[\s\S])*")/g,
    )) {
      if (name === "To") fields.to = unquoteGoString(value);
      else if (name === "Subject") fields.subject = unquoteGoString(value);
      else if (name === "Body") fields.body = unquoteGoString(value);
    }
    records.push(fields);
  }
  return records;
}

const mailboxes = new Map<string, GotifyContainer>();

export function registerMailbox(
  baseUrl: string,
  gotify: GotifyContainer,
): void {
  mailboxes.set(new URL(baseUrl).origin, gotify);
}

export function unregisterMailboxes(gotify: GotifyContainer): void {
  for (const [origin, registered] of mailboxes) {
    if (registered === gotify) mailboxes.delete(origin);
  }
}

function mailboxOf(baseUrl: string): GotifyContainer {
  const gotify = mailboxes.get(new URL(baseUrl).origin);
  if (!gotify) throw new Error(`No Gotify registered for ${baseUrl}`);
  return gotify;
}

const SIGN_IN_CODE_SUBJECT = /sign-in code/i;
const REGISTRATION_CODE_SUBJECT = /confirm your email/i;

function mailedCodes(
  records: MailRecord[],
  subject: RegExp,
  recipient?: string,
): string[] {
  return records
    .filter(
      (r) =>
        subject.test(r.subject ?? "") &&
        (recipient === undefined || r.to === recipient),
    )
    .map((r) => /^\s*(\d{6})\s*$/m.exec(r.body ?? "")?.[1])
    .filter((code): code is string => code !== undefined);
}

async function mailedCodeCount(
  baseUrl: string,
  subject: RegExp,
  recipient?: string,
): Promise<number> {
  const deadline = performance.now() + 15000;
  while (performance.now() < deadline) {
    const records = mailRecords(await gotifyLogs(mailboxOf(baseUrl), deadline));
    if (records) return mailedCodes(records, subject, recipient).length;
    await delay(100);
  }
  throw new Error("Could not read the Gotify mail log");
}

async function waitForMailedCode(
  baseUrl: string,
  subject: RegExp,
  after: number,
  recipient?: string,
  timeoutMs = 15000,
): Promise<string> {
  const deadline = performance.now() + timeoutMs;
  while (performance.now() < deadline) {
    const records = mailRecords(await gotifyLogs(mailboxOf(baseUrl), deadline));
    const codes = records ? mailedCodes(records, subject, recipient) : [];
    const latest = codes.at(-1);
    if (codes.length > after && latest !== undefined) return latest;
    await delay(Math.max(0, Math.min(200, deadline - performance.now())));
  }
  throw new Error(
    `No new ${subject} code in Gotify logs within ${timeoutMs}ms`,
  );
}

export function signInCodeCount(
  baseUrl: string,
  recipient?: string,
): Promise<number> {
  return mailedCodeCount(baseUrl, SIGN_IN_CODE_SUBJECT, recipient);
}

export function waitForSignInCode(
  baseUrl: string,
  after: number,
  recipient?: string,
  timeoutMs = 15000,
): Promise<string> {
  return waitForMailedCode(
    baseUrl,
    SIGN_IN_CODE_SUBJECT,
    after,
    recipient,
    timeoutMs,
  );
}

export function registrationCodeCount(
  baseUrl: string,
  recipient: string,
): Promise<number> {
  return mailedCodeCount(baseUrl, REGISTRATION_CODE_SUBJECT, recipient);
}

export function waitForRegistrationCode(
  baseUrl: string,
  recipient: string,
  after = 0,
): Promise<string> {
  return waitForMailedCode(
    baseUrl,
    REGISTRATION_CODE_SUBJECT,
    after,
    recipient,
  );
}

export function latestMailLink(
  logs: string,
  baseUrl: string,
  recipient: string,
  pathname: MailPath,
): string | undefined {
  let latest: string | undefined;
  for (const record of mailRecords(logs) ?? []) {
    if (record.to !== recipient) continue;
    for (const link of (record.body ?? "").matchAll(/https?:\/\/[^\s<>"']+/g)) {
      const url = new URL(link[0]);
      if (url.pathname === pathname && url.searchParams.get("token")) {
        latest = `${baseUrl}${url.pathname}${url.search}`;
      }
    }
  }
  return latest;
}

async function gotifyLogs(
  gotify: GotifyContainer,
  deadline: number,
): Promise<string> {
  const { stdout } = await execFileAsync("docker", ["logs", gotify.getId()], {
    encoding: "utf8",
    timeout: Math.max(1, Math.ceil(deadline - performance.now())),
    killSignal: "SIGKILL",
    maxBuffer: 4 * 1024 * 1024,
  });
  return stdout;
}

export async function waitForMail(
  gotify: GotifyContainer,
  recipient: string,
  subject: RegExp,
  timeoutMs = 15000,
): Promise<string> {
  const deadline = performance.now() + timeoutMs;
  while (performance.now() < deadline) {
    const records = mailRecords(await gotifyLogs(gotify, deadline));
    const mail = records
      ?.filter((r) => r.to === recipient && subject.test(r.subject ?? ""))
      .at(-1);
    if (mail) return mail.body ?? "";
    await delay(Math.max(0, Math.min(200, deadline - performance.now())));
  }
  throw new Error(
    `No mail for ${recipient} with subject ${subject} in Gotify logs within ${timeoutMs}ms`,
  );
}

export async function waitForMailLink(
  gotify: GotifyContainer,
  baseUrl: string,
  recipient: string,
  pathname: MailPath,
  timeoutMs = 15000,
): Promise<string> {
  const deadline = performance.now() + timeoutMs;
  while (performance.now() < deadline) {
    const stdout = await gotifyLogs(gotify, deadline);
    const link = latestMailLink(stdout, baseUrl, recipient, pathname);
    if (link) return link;
    await delay(Math.max(0, Math.min(200, deadline - performance.now())));
  }
  throw new Error(
    `No ${pathname} mail for ${recipient} in Gotify logs within ${timeoutMs}ms`,
  );
}
