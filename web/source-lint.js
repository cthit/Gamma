import { basename, extname } from "node:path";
import { crc32 } from "node:zlib";
import tseslint from "typescript-eslint";

const quoted = /"""(?:\\[\s\S]|(?!""")[^\\])*"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'/;
const block = /\/\*[\s\S]*?\*\//;
const slash = /\/\/[^\r\n]*/;
const hash = /#[^\r\n]*/;

function outsideStrings(...comments) {
  return new RegExp(
    [quoted.source, "(?<comment>" + comments.map((rule) => rule.source).join("|") + ")"].join("|"),
    "gm",
  );
}

const cStyle = outsideStrings(block, slash);
const sql = outsideStrings(block, /--[^\r\n]*/);
const hashComments = outsideStrings(hash);
const shell = outsideStrings(/(?<![^\s;&|()])#[^\r\n]*/);
const spacedHash = outsideStrings(/(?<!\S)#[^\r\n]*/);
const hashLines = /^(?<comment>[ \t]*#[^\r\n]*)/gm;
const nix = outsideStrings(block, hash);
const css = outsideStrings(block);
const markup = /(?<comment><!--[\s\S]*?-->)/g;
const batch = /^(?<comment>[ \t]*@?(?:rem\b|::)[^\r\n]*)/gim;
const properties = /^(?<comment>[ \t]*[#!][^\r\n]*)/gm;

function syntax(file, required = true) {
  const extension = file === "flake.lock" ? ".json" : extname(file).toLowerCase();
  if (/\.[cm]?[jt]sx?$/.test(extension)) return tseslint.parser;
  if (
    [".java", ".groovy", ".gradle", ".proto", ".json", ".jsonc", ".kt", ".kts"].includes(extension)
  )
    return cStyle;
  const name = basename(file);
  if (extension === ".sh" || name === "gradlew") return shell;
  if ([".yml", ".yaml"].includes(extension) || ["CODEOWNERS", "Dockerfile"].includes(name))
    return spacedHash;
  if ([".py", ".toml"].includes(extension) || ["Makefile", "robots.txt"].includes(name))
    return hashComments;
  if ([".gitignore", ".prettierignore"].includes(name)) return hashLines;
  if ([".html", ".xml", ".svg", ".md"].includes(extension)) return markup;
  if (extension === ".css") return css;
  if (extension === ".sql") return sql;
  if (extension === ".nix") return nix;
  if (extension === ".properties") return properties;
  if (extension === ".bat") return batch;
  if (required) throw new Error("Classify the comment syntax of " + file);
  return null;
}

export function codeFile(file, { tracked = true } = {}) {
  if (
    /^app\/src\/test\/resources\/[^/]+\.txt$/.test(file) ||
    /\.(?:jpg|jpeg|png|ico|webp|woff2|jar)$/.test(file) ||
    file === "LICENSE" ||
    file === "gradle/wrapper/NOTICE" ||
    /^web\/src\/assets\/fonts\/OFL-[^/]+\.txt$/.test(file)
  )
    return false;
  return syntax(file, tracked) !== null;
}

const migrations = "app/src/main/resources/db/migration/";
const releasedFlywayChecksums = new Map([
  [migrations + "V1__BASE.sql", 279678195],
  [migrations + "V6__WIDEN_ALLOW_LIST_CID.sql", 1747989419],
  [migrations + "V8__EMAIL_CHANGE.sql", 138934974],
  [migrations + "V9__CLIENT_AUTHORITY_SUPER_GROUP_POST.sql", -1634721463],
  [migrations + "V10__SESSIONS_REVOKED_AT.sql", -1812268483],
  [migrations + "V12__DELETION_CLEANUP.sql", 726691704],
  [migrations + "V16__EMAIL_CHANGE_REVOKES_LINKS.sql", 674339143],
  [migrations + "V17__APPLICATION_SECRETS.sql", -1118131016],
  [migrations + "V18__GROUP_YEARS.sql", -271023265],
]);

export function sourceViolation(file, source) {
  const released = releasedFlywayChecksums.get(file);
  if (released !== undefined) {
    const checksum = crc32(source.replace(/^\uFEFF/, "").replace(/[\r\n]/g, "")) | 0;
    if (checksum !== released) return file + " has changed. Restore the released Flyway migration.";
    return;
  }
  const [first] = commentRanges(file, source);
  if (first) {
    const line = source.slice(0, first[0]).split(/\r\n?|\n/).length;
    return file + ":" + line + " Remove the comment.";
  }
}

function translateJavaUnicodeEscapes(source) {
  const escapes = [];
  const translated = source.replace(/\\\\|\\u+([\da-fA-F]{4})/g, (raw, hex, start) => {
    if (!hex) return raw;
    escapes.push({ start, removed: raw.length - 1 });
    return String.fromCharCode(parseInt(hex, 16));
  });
  function originalOffset(offset) {
    for (const { start, removed } of escapes) {
      if (offset <= start) break;
      offset += removed;
    }
    return offset;
  }
  return { translated, originalOffset };
}

export function commentRanges(file, source) {
  const extension = extname(file).toLowerCase();
  const rule = syntax(file);
  if (rule === tseslint.parser) {
    const tree = tseslint.parser.parseForESLint(source, {
      filePath: file,
      comment: true,
      range: true,
      jsx: extension.endsWith("x"),
    });
    return tree.ast.comments.map((comment) => comment.range);
  }
  if (extension === ".java" && source.includes("\\u")) {
    const { translated, originalOffset } = translateJavaUnicodeEscapes(source);
    return rangesOutsideStrings(translated, cStyle).map((range) => range.map(originalOffset));
  }
  const ranges = rangesOutsideStrings(source, rule);
  const executableScript = rule === shell || extension === ".py";
  return executableScript && source.startsWith("#!/") ? ranges.slice(1) : ranges;
}

function rangesOutsideStrings(source, rule) {
  return [...source.matchAll(rule)]
    .filter((match) => match.groups.comment)
    .map((match) => [match.index, match.index + match[0].length]);
}
