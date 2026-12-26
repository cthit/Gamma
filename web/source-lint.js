import { basename, extname } from "node:path";
import tseslint from "typescript-eslint";

const quoted = /"""(?:\\[\s\S]|(?!""")[^\\])*"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'/;
const block = /\/\*[\s\S]*?\*\//;
const slash = /\/\/[^\r\n]*/;
const hash = /(?<!\S)#[^\r\n]*/;

function outsideStrings(...comments) {
  return new RegExp(
    [quoted.source, "(?<comment>" + comments.map((rule) => rule.source).join("|") + ")"].join("|"),
    "gm",
  );
}

const cStyle = outsideStrings(block, slash);
const sql = outsideStrings(block, /--[^\r\n]*/);
const shell = outsideStrings(hash);
const nix = outsideStrings(block, hash);
const css = outsideStrings(block);
const markup = /(?<comment><!--[\s\S]*?-->)/g;
const batch = /^(?<comment>[ \t]*@?(?:rem\b|::)[^\r\n]*)/gim;
const properties = /^(?<comment>[ \t]*[#!][^\r\n]*)/gm;

function syntax(file, extension) {
  if (
    [".java", ".groovy", ".gradle", ".proto", ".json", ".jsonc", ".kt", ".kts"].includes(extension)
  )
    return cStyle;
  if (
    [".sh", ".yml", ".yaml", ".py", ".toml"].includes(extension) ||
    [
      "gradlew",
      "Makefile",
      "Dockerfile",
      "CODEOWNERS",
      ".gitignore",
      ".prettierignore",
      "robots.txt",
    ].includes(basename(file))
  )
    return shell;
  if ([".html", ".xml", ".svg", ".md"].includes(extension)) return markup;
  if (extension === ".css") return css;
  if (extension === ".sql") return sql;
  if (extension === ".nix") return nix;
  if (extension === ".properties") return properties;
  if (extension === ".bat") return batch;
  throw new Error("Classify the comment syntax of " + file);
}

const releasedMigrationsWithComments = new Set(
  [
    "V1__BASE.sql",
    "V6__WIDEN_ALLOW_LIST_CID.sql",
    "V8__EMAIL_CHANGE.sql",
    "V9__CLIENT_AUTHORITY_SUPER_GROUP_POST.sql",
    "V10__SESSIONS_REVOKED_AT.sql",
    "V12__DELETION_CLEANUP.sql",
    "V16__EMAIL_CHANGE_REVOKES_LINKS.sql",
    "V17__APPLICATION_SECRETS.sql",
    "V18__GROUP_YEARS.sql",
  ].map((name) => "app/src/main/resources/db/migration/" + name),
);

export function codeFile(file) {
  return (
    !releasedMigrationsWithComments.has(file) &&
    !/^app\/src\/test\/resources\/[^/]+\.txt$/.test(file) &&
    !/\.(?:jpg|jpeg|png|ico|webp|woff2|jar)$/.test(file) &&
    file !== "LICENSE" &&
    file !== "gradle/wrapper/NOTICE" &&
    !/^web\/src\/assets\/fonts\/OFL-[^/]+\.txt$/.test(file)
  );
}

function javaUnicodeEscapes(source) {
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
  if (/\.[cm]?[jt]sx?$/.test(extension)) {
    const tree = tseslint.parser.parseForESLint(source, {
      filePath: file,
      comment: true,
      range: true,
      jsx: extension.endsWith("x"),
    });
    return tree.ast.comments.map((comment) => comment.range);
  }
  if (extension === ".java" && source.includes("\\u")) {
    const { translated, originalOffset } = javaUnicodeEscapes(source);
    return rangesOutsideStrings(translated, cStyle).map((range) => range.map(originalOffset));
  }
  return rangesOutsideStrings(source, syntax(file, file === "flake.lock" ? ".json" : extension));
}

function rangesOutsideStrings(source, rule) {
  return [...source.matchAll(rule)]
    .filter(
      (match) =>
        match.groups.comment &&
        !(match.index === 0 && match[0].startsWith("#!/") && rule === shell),
    )
    .map((match) => [match.index, match.index + match[0].length]);
}
