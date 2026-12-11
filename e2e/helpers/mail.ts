import { execFile } from "node:child_process";
import { setTimeout as delay } from "node:timers/promises";
import { promisify } from "node:util";
import type { StartedTestContainer } from "testcontainers";

const execFileAsync = promisify(execFile);
type MailPath = "/register" | "/forgot-password/finalize" | "/me/confirm-email";

// Go's %#v uses quoted Go strings, not JSON: \a, \v, \xNN, octal and
// \UNNNNNNNN escapes are valid too. Decode byte escapes before UTF-8 decoding.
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

// Returns the complete Gotify mail records in the logs, or undefined when the
// last record is still being written.
function mailRecords(logs: string): MailRecord[] | undefined {
  const marker = /Sending mail:\s*gotify\.Mail\{/g;
  const records: MailRecord[] = [];
  while (marker.exec(logs) !== null) {
    const start = marker.lastIndex;
    let depth = 1;
    let quoted = false;
    let escaped = false;
    let end = start;
    // Braces and newlines may occur in mail content or attachment structs.
    // Only a complete outer struct is a complete log record.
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
    // A snapshot can end while Gotify is writing a record. Wait for the next
    // snapshot instead of returning an older match ahead of that record.
    if (depth !== 0) return undefined;
    const record = logs.slice(start, end - 1);
    marker.lastIndex = end;
    const fields: MailRecord = {};
    // Match every quoted field, consuming strings whole so field-like text in
    // a subject/body cannot be mistaken for the top-level recipient or body.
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

const mailboxes = new Map<string, Pick<StartedTestContainer, "getId">>();

/** Remembers which Gotify receives the mail of the Gamma at baseUrl. */
export function registerMailbox(
  baseUrl: string,
  gotify: Pick<StartedTestContainer, "getId">,
): void {
  mailboxes.set(new URL(baseUrl).origin, gotify);
}

function mailboxOf(baseUrl: string): Pick<StartedTestContainer, "getId"> {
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

/** How many sign-in codes the Gamma at baseUrl has mailed so far. */
export function signInCodeCount(
  baseUrl: string,
  recipient?: string,
): Promise<number> {
  return mailedCodeCount(baseUrl, SIGN_IN_CODE_SUBJECT, recipient);
}

/** Waits for a sign-in code mailed after the first `after` ones, and returns the newest one. */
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

/** How many codes confirming a new account's email have been mailed to the recipient. */
export function registrationCodeCount(
  baseUrl: string,
  recipient: string,
): Promise<number> {
  return mailedCodeCount(baseUrl, REGISTRATION_CODE_SUBJECT, recipient);
}

/** Waits for a code confirming a new account's email, mailed after the first `after` ones. */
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
        // Preserve the actual mailed path/query; BASE_URL uses the internal
        // container port, so navigate through Gamma's externally mapped origin.
        latest = `${baseUrl}${url.pathname}${url.search}`;
      }
    }
  }
  return latest;
}

async function gotifyLogs(
  gotify: Pick<StartedTestContainer, "getId">,
  deadline: number,
): Promise<string> {
  // Read a finite snapshot, not `docker logs --follow`. execFile buffers
  // partial stdout chunks with a UTF-8 decoder and closes its pipe listeners
  // when the process exits. Its timeout kills a stuck reader as well.
  const { stdout } = await execFileAsync("docker", ["logs", gotify.getId()], {
    encoding: "utf8",
    timeout: Math.max(1, Math.ceil(deadline - performance.now())),
    killSignal: "SIGKILL",
    maxBuffer: 4 * 1024 * 1024,
  });
  return stdout;
}

/** Waits for a mail to the recipient whose subject matches, and returns its body. */
export async function waitForMail(
  gotify: Pick<StartedTestContainer, "getId">,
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
  gotify: Pick<StartedTestContainer, "getId">,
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
