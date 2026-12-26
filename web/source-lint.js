import { basename, extname } from "node:path";
import tseslint from "typescript-eslint";

const quoted = /"""(?:\\[\s\S]|(?!""")[\s\S])*"""|"(?:\\.|[^"\\\n])*"|'(?:\\.|[^'\\\n])*'/;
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

export function codeFile(file) {
  return (
    !/^app\/src\/main\/resources\/db\/migration\/[^/]+\.sql$/.test(file) &&
    !/^app\/src\/test\/resources\/[^/]+\.txt$/.test(file) &&
    !/\.(?:jpg|jpeg|png|ico|webp|woff2|jar)$/.test(file) &&
    file !== "LICENSE" &&
    file !== "gradle/wrapper/NOTICE" &&
    !/^web\/src\/assets\/fonts\/OFL-[^/]+\.txt$/.test(file)
  );
}

export function firstDisallowedComment(file, source) {
  const java = /^(?:app|buildSrc)\/src\/(?:main|test)\/java\/.+\.java$/.test(file);
  return commentRanges(file, source).find(([start, end]) => {
    if (!java) return true;
    const lineStart = source.lastIndexOf("\n", start - 1) + 1;
    if (source.slice(lineStart, start).trim()) return true;
    if (source.startsWith("//", start)) return false;
    return !source.startsWith("/**", start) || !/^[ \t]*(?:\r?\n|$)/.test(source.slice(end));
  });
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
  const rule = syntax(file, file === "flake.lock" ? ".json" : extension);
  return [...source.matchAll(rule)]
    .filter(
      (match) =>
        match.groups.comment &&
        !(match.index === 0 && match[0].startsWith("#!/") && rule === shell),
    )
    .map((match) => [match.index, match.index + match[0].length]);
}
