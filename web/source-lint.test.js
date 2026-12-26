import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { fileURLToPath, URL } from "node:url";
import { codeFile, commentRanges } from "./source-lint.js";

test("source files contain no comments", () => {
  const root = fileURLToPath(new URL("../", import.meta.url));
  const files = execFileSync(
    "git",
    ["ls-files", "-z", "--cached", "--others", "--exclude-standard"],
    { cwd: root, encoding: "utf8" },
  ).split("\0");
  const violations = [];
  for (const file of files) {
    if (!file || !codeFile(file)) continue;
    const path = join(root, file);
    if (!existsSync(path)) continue;
    const source = readFileSync(path, "utf8");
    const [first] = commentRanges(file, source);
    if (first) violations.push(file + ":" + source.slice(0, first[0]).split("\n").length);
  }
  assert.deepEqual(violations, [], "Remove comments from " + violations.join(", "));
});

test("literals, regexes and executable directives remain valid", () => {
  for (const [file, source] of [
    ["A.java", 'String url = "https://service/*";'],
    ["B.java", 'String sample = """\n// example\n""";'],
    ["C.java", 'String path = "/assets/**";'],
    ["D.java", 'String literal = "\\u002f\\u002f";'],
    ["E.java", 'String literal = "\\\\u0022 // still text";'],
    ["query.sql", "SELECT '-- literal', '/* literal */'"],
    ["page.tsx", '<a href="https://example.test">{/\\//.source}</a>'],
    ["ci.yml", 'url: "value #1"'],
    ["colors.css", "body { color: #fee; }"],
    ["gradlew", '#!/bin/sh\necho "$#"'],
    ["test.gradle", 'include("db/migration/**")'],
    ["x.proto", 'option java_package = "gamma";'],
  ])
    assert.deepEqual(commentRanges(file, source), [], file);
});

test("the ban applies to new migrations and all SQL outside the released files", () => {
  const migrations = "app/src/main/resources/db/migration/";
  assert.equal(codeFile(migrations + "V1__BASE.sql"), false);
  assert.equal(codeFile(migrations + "V1__OTHER.sql"), true);
  assert.equal(codeFile(migrations + "V29__NEXT.sql"), true);
  assert.equal(codeFile("operations/V1__BASE.sql"), true);
  assert.equal(codeFile("app/src/test/resources/who-may-call.txt"), false);
  assert.equal(codeFile("web/public/robots.txt"), true);
  assert.equal(codeFile("app/src/test/resources/query.sql"), true);
});

test("Java comments are forbidden in application, test, package and build sources", () => {
  for (const file of [
    "app/src/main/java/example/Example.java",
    "app/src/main/java/example/package-info.java",
    "app/src/test/java/example/ExampleTest.java",
    "buildSrc/src/main/java/example/Generator.java",
    "e2e/fixtures/Example.java",
  ]) {
    assert.ok(codeFile(file));
    for (const comment of [
      "// note",
      "/// docs",
      "/** docs */",
      "/* block */",
      "/**\n * docs\n */",
    ]) {
      const source = "  " + comment + "\nclass Example {}";
      assert.deepEqual(commentRanges(file, source), [[2, 2 + comment.length]], file);
    }
  }
});

test("Java comment offsets refer to the source before Unicode escape translation", () => {
  const prefix = 'String url = "\\u002f\\u002f"; ';
  const line = "\\u002f\\uu002f note";
  const block = "/\\u002a note \\u002a/";
  const source = prefix + line + "\r\n" + block;
  assert.deepEqual(
    commentRanges("Example.java", source).map(([a, b]) => source.slice(a, b)),
    [line, block],
  );
});

test("standalone, inline, block, JSX and configuration comments are rejected", () => {
  for (const [file, source] of [
    ["A.java", "/** docs */ class A {}"],
    ["B.java", "int x; // note"],
    ["x.proto", "string x = 1; /* note */"],
    ["view.tsx", "<div>{/* note */}</div>"],
    ["ui.ts", "const x = 1; // note"],
    ["x.js", "// only"],
    ["api.gradle", "plugins {} // note"],
    ["style.css", "body { /* note */ }"],
    ["menu.svg", "<!-- note -->"],
    ["pipeline.yaml", "jobs: # note"],
    ["version.properties", "! note"],
    ["gradlew", "run # note"],
    ["gradlew.bat", "@rem note"],
    ["flake.nix", "/* note */"],
    ["query.sql", "select 1 -- note"],
  ])
    assert.equal(commentRanges(file, source).length, 1, file);
  assert.throws(() => commentRanges("new.lang", ""), /Classify/);
});
