import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { existsSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { test } from "node:test";
import { fileURLToPath, URL } from "node:url";
import { codeFile, commentRanges } from "./source-lint.js";

test("source is free of comments outside database migrations", () => {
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
    const first = commentRanges(file, source)[0];
    if (first) violations.push(file + ":" + source.slice(0, first[0]).split("\n").length);
  }
  assert.deepEqual(violations, []);
});

test("literals, regexes, executable directives and migrations remain valid", () => {
  for (const [file, source] of [
    ["A.java", 'String url = "https://service/*";'],
    ["B.java", 'String sample = """\n// example\n""";'],
    ["page.tsx", '<a href="https://example.test">{/\\//.source}</a>'],
    ["ci.yml", 'url: "value #1"'],
    ["colors.css", "body { color: #fee; }"],
    ["gradlew", '#!/bin/sh\necho "$#"'],
    ["test.gradle", 'include("db/migration/**")'],
    ["x.proto", 'option java_package = "gamma";'],
  ])
    assert.deepEqual(commentRanges(file, source), [], file);
  assert.equal(codeFile("app/src/main/resources/db/migration/V2__DATA.sql"), false);
  assert.equal(codeFile("app/src/test/resources/query.sql"), true);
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
