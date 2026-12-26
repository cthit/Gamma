# Notes from the rethink of the Java

Written for whoever reviews `private/rethink-java`. How the code is organised is in
[app/README.md](app/README.md), and how to write a test in
[the guide to the tests](app/src/test/java/it/chalmers/gamma/testing/README.md). This file can be
deleted when the branch is merged.

The protocols, web application, browser tests and production resources, including migrations,
are unchanged. The repository lint check in `web/` now recognizes plain-text test fixtures
and allows standalone Javadoc and explanatory lines in the Java source trees.

## What behaves differently

On purpose, each with a test:

- A wrong authenticator code, mailed code or recovery key is no longer kept in the session. It was
  stored in plain text in Redis, with the last error of Spring Security.
- The page of the mailed code, opened several times at once, no longer sometimes answers 500. The
  notification was inserted twice when the first mail was being delivered at that moment.
- Saving the profile or a picture while the account is being deleted says that the user was not
  found. It used to claim success, or to blame the picture.

Small things that came with the new structure:

- Lists in the public API that had no defined order (groups of a client, groups of a person) are
  now newest first.
- When several things are wrong at once, another one of them can be reported first: unknown super
  groups before unknown posts in an authority, and the same for the own names of posts.
- Older records can be read even when they have a short name with capitals, an unusual email
  prefix, or a cid, address or language code that would fail validation today. Forms still
  validate new values. An administrator can correct an older email or language code. OAuth
  reports a locale for English and Swedish regardless of case and omits unrecognized codes.
- If a group has several image rows, the most recently updated row supplies both images and
  their versions. The directory shows each membership once. No migration removes older rows.
- Mock clients and their keys are created in one transaction so a key conflict leaves the
  full list ready to retry on the next start.
- A pending registration lives as long as its link. The separate cap of 15 minutes is gone.
- A call with both an API key and a session cookie no longer changes the session id.
- Resetting an API key that was deleted at the same moment gives "not found" instead of a 500.
- New clients without restrictions get no row in `g_client_restriction`, and `restriction_id` stays
  null. Nothing reads it without a fallback.
- Editing a group with no images leaves the image row absent. The old code could insert an empty
  row. Both versions show the same default pictures.
- Refused calls are logged at INFO with path and reason. Logger names follow the new classes, so
  check filters or alarms that use the names of loggers.
- Mock data is not checked against the rules of the forms.

## Old bugs that are still there

They were found on the way and left alone, since the features were to stay the same. Most have a
test that pins today's behaviour, so a fix starts with changing that test.

Worth fixing first:

- Images are only public without a query. The `picture` claim has `?v=...`, so a service that loads
  it for someone who is not signed in to Gamma in that browser gets a redirect to the login page.
- `POST /oauth2/token` answers 500 if the stored secret of the client has a lower bcrypt cost than
  the encoder. If Spring raises its default cost, that breaks every client.
- A refusal during `/oauth2/authorize` is a 500 page instead of an OAuth error, for example when a
  client asks only for `openid` and the person has not approved it. Someone outside the required
  super group also gets the status 500, with the right page.

Smaller:

- `GET /api/allow-list/v1` is refused for every key. `POST` answers 206 with every cid as failed for
  a key of the wrong type, and 500 for `{}`.
- The avatar and banner of a group that does not exist, or whose file is gone, answer 500.
- `POST /webauthn/register` answers 500 for refusals that are deliberate.
- An authority saved while one of its posts is deleted answers with an internal error.
- An old group without a version that is deleted while someone saves it comes back.
- How long the answer takes shows whether the id of an API key exists.
- The rule for email prefixes of posts refuses `a.b.c` and accepts digits and capitals. Its text
  says otherwise, and has two spelling mistakes.
- Locking an account leaves the mailed link of an email change, so it works again if the account is
  unlocked before the link expires.
- An administrator can turn on email recovery, which does nothing for them.
- Names of posts are not trimmed, unlike names of groups.
- On the page of an authority, super groups are sorted without regard to case and posts with it.
- The line about mock users at startup says that the password is `value`. It is `password1337`.

## Suggestions that change what people see

- There are several texts for the same mistake with a password (not the same, not correct).
- `SetPostOrder` answers `failed_precondition` when someone else changed the order. With `aborted`
  the web app would offer to reload, as it does elsewhere.
- `PostService` is in `people.proto`, but belongs with the groups.

## Upgrade and rollback

Session attributes keep their original class names in Redis. If you move a class
that occurs in a session, update [StoredClasses](app/src/main/java/it/chalmers/gamma/signin/StoredClasses.java)
and keep the serialized fields compatible. [SessionStorageConfigTest](app/src/test/java/it/chalmers/gamma/signin/SessionStorageConfigTest.java)
reads attributes from before the rewrite and checks the names written back. An isolated restart
test also exercised the two application versions in both orders on the same PostgreSQL database,
Redis and upload directory. The checked flows agreed, including pending setup and queued mail.

The side-by-side account checks used 9,852 requests across 392 combinations of old and new
versions. They covered setup, registration, password reset and email changes. One reported
expiry difference came from rounding to the nearest two minutes. Across 74 measurements the
Redis expiry was within four milliseconds of the stored deadline. A registration cancellation
also raced mail delivery. Both versions agreed in 37 runs with the mail already delivered and
37 with delivery unavailable.

## Verification of the combined branch

- `./gradlew check` and `./gradlew -PskipWeb :app:test` each passed all 1,763 tests.
- Type checking, lint and formatting passed in both `web/` and `e2e/`, including 11 web lint tests.
- 346 of 347 browser tests passed in the full run. Docker timed out binding the Redis port for
  the remaining test. It passed on its own with one worker and the same application image.
- All 11 upgrade and rollback tests from version 18 passed.
- The protocol compatibility check passed against the starting commit `152f8008`.

## Test coverage

The access test reads all 129 RPCs from the Protobuf descriptor set and tries nine callers
per method. Its answers matched the previous table after sorting. In isolated copies, adding
a new service, calling a missing method and forcing an HTTP 500 each failed the test. Removing
a package guide also made Gradle rerun and fail the architecture test without a forced rebuild.

About 1,350 deliberate changes helped identify missing assertions. The suite now checks the
cache headers of scripts, pictures and `robots.txt`, the local hours of the two daily jobs in
winter and summer, and the decision about trusting a browser after a concurrent revocation.
The revocation test reproduces the state between steps without relying on thread timing.

The 15-second mail read timeout was checked separately with a local server that accepted a
request and delayed its response. The client reported failure after 15 seconds and the next
delivery succeeded. The regular suite covers failed delivery and retries without that wait.
