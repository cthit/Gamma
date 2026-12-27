import assert from "node:assert/strict";
import { execFileSync } from "node:child_process";
import { existsSync, readdirSync, readFileSync } from "node:fs";
import { join } from "node:path";
import { env } from "node:process";
import { test } from "node:test";
import { fileURLToPath, URL } from "node:url";
import { codeFile, commentRanges, sourceViolation } from "./source-lint.js";

const root = fileURLToPath(new URL("../", import.meta.url));

function assertNoComments(directory, files) {
  const violations = [];
  for (const file of files) {
    const violation = sourceViolation(file, readFileSync(join(directory, file), "utf8"));
    if (violation) violations.push(violation);
  }
  assert.deepEqual(violations, [], violations.join("\n"));
}

test("source files contain no comments", () => {
  const entries = execFileSync(
    "git",
    ["ls-files", "-z", "-t", "--cached", "--others", "--exclude-standard"],
    { cwd: root, encoding: "utf8" },
  ).split("\0");
  const files = [];
  for (const entry of entries) {
    const file = entry.slice(2);
    if (!file || !existsSync(join(root, file))) continue;
    if (codeFile(file, { tracked: entry[0] !== "?" })) files.push(file);
  }
  assertNoComments(root, files);
});

test("unknown local files stay private and tracked formats need a comment rule", () => {
  for (const file of ["notes.csv", ".env.local", "new.example"]) {
    assert.equal(codeFile(file, { tracked: false }), false);
    assert.throws(() => codeFile(file), /Classify the comment syntax/);
  }
});

test("new source files are checked even before staging", () => {
  for (const file of [
    "Example.java",
    "V40__NEW.sql",
    "web/src/Page.tsx",
    "Makefile",
    "flake.lock",
  ]) {
    assert.equal(codeFile(file, { tracked: false }), true);
  }
});

const generatedRpc = env.GAMMA_RPC_SOURCES;
if (generatedRpc) {
  test("Gamma's generated RPC sources contain no comments", () => {
    const files = readdirSync(generatedRpc, { recursive: true }).filter((file) =>
      file.endsWith(".java"),
    );
    assert.ok(files.length > 0, "Expected generated RPC sources");
    assertNoComments(generatedRpc, files);
  });
}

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
    ["ci.yml", "url: https://example.test/#section"],
    ["colors.css", "body { color: #fee; }"],
    ["gradlew", '#!/bin/sh\necho "$#"'],
    ["run.sh", "#!/bin/sh\necho ${name#prefix}"],
    ["setup.py", "#!/usr/bin/env python3\ntext = '#1'"],
    ["test.gradle", 'include("db/migration/**")'],
    ["x.proto", 'option java_package = "gamma";'],
  ])
    assert.deepEqual(commentRanges(file, source), [], file);
});

test("only the original contents of released Flyway migrations can keep comments", () => {
  const migrations = "app/src/main/resources/db/migration/";
  const file = migrations + "V1__BASE.sql";
  const original = readFileSync(join(root, file), "utf8");
  assert.ok(codeFile(file));
  assert.equal(sourceViolation(file, original), undefined);
  assert.equal(sourceViolation(file, original.replace(/\r?\n/g, "\r\n")), undefined);
  assert.match(sourceViolation(file, original + "\n-- new"), /Restore/);
  for (const other of [
    migrations + "V1__OTHER.sql",
    migrations + "V29__NEXT.sql",
    "operations/V1__BASE.sql",
  ]) {
    assert.ok(codeFile(other));
    assert.match(sourceViolation(other, original), /Remove the comment/);
  }
});

test("test data is distinct from code and configuration", () => {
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
      assert.match(sourceViolation(file, source), /:1 Remove the comment/);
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
  assert.match(sourceViolation("A.java", prefix + "\r\n" + block), /A.java:2 /);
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
    ["pipeline.yaml", "#!/bin/sh"],
    ["Dockerfile", "RUN echo text # note"],
    ["CODEOWNERS", "* @user # note"],
    [".gitignore", "# note"],
    ["config.toml", "count = 1# note"],
    ["script.py", "count = 1# note"],
    ["run.sh", "#!/bin/sh\necho done;# note"],
    ["version.properties", "! note"],
    ["gradlew", "run # note"],
    ["gradlew.bat", "@rem note"],
    ["flake.nix", "/* note */"],
    ["flake.nix", "x = 0;# note"],
    ["query.sql", "select 1 -- note"],
  ])
    assert.equal(commentRanges(file, source).length, 1, file);
  assert.throws(() => commentRanges("new.lang", ""), /Classify/);
});
