# The Java of Gamma

One Gradle module, one Spring Boot process and one package per feature. Start here to find your way,
then open the package you need. Each has a `package-info.java` that says where to begin.

## Where things are

A package may only use the packages above it in this list, which
[ArchitectureTest](src/test/java/it/chalmers/gamma/ArchitectureTest.java) checks. So you never have to
read what comes after a package to understand it.

| Package | What it does |
| --- | --- |
| `platform` | what every feature needs: refusals, form rules, SQL, RPC, encryption, daily limits |
| `access` | who a request comes from |
| `mail` | sending mail |
| `images` | the files of pictures |
| `people` | the accounts, and who may see whom |
| `groups` | super groups, groups, posts and memberships |
| `directory` | search, pictures and the public API about people and groups |
| `signin` | signing in, sessions, and everything that lets someone in to an account |
| `deletion` | asking other services to delete what they know about someone |
| `accounts` | changing and deleting accounts, and choosing administrators |
| `registration` | getting an account, and a forgotten password |
| `clients` | the services people sign in to, and API keys |
| `oauth` | OAuth 2.0 and OpenID Connect |
| `web` | where requests come in, and who gets past |
| `bootstrap` | what is created when Gamma starts |

## From a click to the database

Take the page where an administrator adds a post, such as chairperson.

1. [proto/](../proto) says that `PostService` has a method `CreatePost`. The build makes the interface
   `PostServiceRpc` from it, and the same call for the web interface.
2. [PostsRpc](src/main/java/it/chalmers/gamma/groups/PostsRpc.java) implements it. `@Allow(Who.ADMIN)`
   says who may call. The method checks the form and translates between messages and Java.
3. [Posts](src/main/java/it/chalmers/gamma/groups/Posts.java) has the rules for posts, and their SQL.

The first step is in [people.proto](../proto/gamma/web/v1/people.proto). There is nothing else between them. Most features look like this, with one class named `...Rpc` and one
named after the thing. The public API under `/api` has a `...Controller` instead of an `...Rpc`.

For a new call, run [WhoMayCallTest](src/test/java/it/chalmers/gamma/web/WhoMayCallTest.java).
It finds every method in the Protobuf descriptor set, including services in new files, and tries
each one as every kind of user. Review the new row in `app/build/who-may-call.txt` before updating
[who-may-call.txt](src/test/resources/who-may-call.txt). A `yes` means the caller reached the
handler. The empty request may still fail validation. A missing method or server error fails the test.

A new page needs a route in `web/src/routes` and perhaps a link in
`web/src/components/navigation.ts`. Protect the calls the page makes. If the page also requires
a recent sign-in, add it to `letInToPages` in
[SecurityFiltersConfig](src/main/java/it/chalmers/gamma/web/SecurityFiltersConfig.java).

## How to say no

Throw a `Refusal` where you know the reason, with the text the person should read. It becomes the right
answer by itself, and the transaction is rolled back.

```java
throw Refusal.notPossible("The post is still used.");
```

Problems in a form are collected with `FieldErrors`, so that all of them are shown at once.

If you look for a text that someone got and it is not in the Java, it is in `web`. The steps of signing
in and registering only say which of the expected things happened, with an enum in the answer or with
`?error` in the address, and the page has the words for it. If the text is in many places, the log says
which line refused.

## Who may do it

- `@Allow` on an RPC method says who may call it. Gamma does not start if it is missing.
- Rules that depend on the data are in the service, such as "only the owner of the client". Ask
  `Caller.me()`, `Caller.isAdmin()` and so on.
- Someone may lose their rights while they wait for a lock. A change to someone's account therefore
  locks first and asks after that, see [Accounts](src/main/java/it/chalmers/gamma/accounts/Accounts.java).

## The database

- SQL is written where it is used, with [Db](src/main/java/it/chalmers/gamma/platform/db/Db.java). There
  is no other layer. [database-use.txt](src/test/resources/database-use.txt) shows which package writes
  and reads each table, and a test keeps it up to date.
- A form is refused if somebody else saved after it was loaded. Groups, super groups and posts have a
  `version` for that, which the form sends back. Other forms send back all values they loaded, in
  `loaded`. A new field of a person must be added there too.
- A query call (`Get...`, `List...`, `Suggest...`) sees the database as it was at one moment, and can't
  change it. Elsewhere, `@Snapshot` gives the same.
- Transactions take locks in one order, so that two of them never wait for each other: the lock of the
  [administrators](src/main/java/it/chalmers/gamma/platform/db/Lock.java), the account of the
  administrator, the account that is changed, everything else, and last mail.
- A job is a method with `@Scheduled`, such as `removeOldCleared` in
  [DeletionRequests](src/main/java/it/chalmers/gamma/deletion/DeletionRequests.java), which runs every
  night. Give a `cron` the zone `Europe/Stockholm`. Tests run it through
  [Jobs](src/test/java/it/chalmers/gamma/testing/Jobs.java).
- Migrations are in [db/migration](src/main/resources/db/migration). Never change one that is released.

## What can't be changed freely

These are contracts with others, or with what is already stored. The code says so where they are.

- the JSON of the public API and the claims of OAuth, with the order of the fields
- the names and fields of the classes that are kept in sessions, see
  [StoredClasses](src/main/java/it/chalmers/gamma/signin/StoredClasses.java)
- the purposes that keys are derived for, and the keys in Redis

## Tests

[How to write one](src/test/java/it/chalmers/gamma/testing/README.md). Nearly all of them ask a running
Gamma over HTTP, so you can rewrite the code behind a page without touching its tests.

```sh
./gradlew :app:test -PskipWeb                                        # all of them, about 4 minutes
./gradlew :app:test -PskipWeb --tests 'it.chalmers.gamma.groups.*'   # one package
./gradlew :app:spotlessApply                                         # format
```

`-PskipWeb` leaves out the web interface, which takes most of the time of a build.

## Style

- Name a class after the thing, in the words people at the division use. Not after its role in the code.
- No interface with one implementation, and no class that only passes calls on.
- Keep it package-private until another package needs it.
- One Javadoc per class says what the thing is and the rule or two that matter. In the code, only
  explain what would surprise a reader: a lock, an odd order, an old format.
