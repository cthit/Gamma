# How to write a test

Almost every test asks the running Gamma, over HTTP and with a real PostgreSQL and Redis, and then
looks at the answer. Prefer this approach for features so that a page can be rewritten without
touching its tests. For internal decisions that HTTP cannot isolate, such as a scheduled job's
local time, use a focused test of the relevant class.

Gamma starts once per run. Each feature test begins with empty stores.

```java
class PostsTest extends GammaTest {

  @Test
  void aPostThatSomeoneHoldsIsNotDeleted() {
    var chairman = given.post("Chairman");
    var digit = given.group("digit25", given.committee("digit"));
    given.membership(given.member("bruno"), digit, chairman);
    var posts = signIn(given.admin("alice")).rpc(PostServiceRpc.class);

    var refused = refused(() -> posts.deletePost(delete(chairman)));

    assertThat(refused.code()).isEqualTo("failed_precondition");
    assertThat(count("g_post")).isOne();
  }
}
```

Run one package or class, and format before you commit:

    ./gradlew :app:test -PskipWeb --tests 'it.chalmers.gamma.groups.*'
    ./gradlew :app:spotlessApply

## What there is

| To | use |
| --- | --- |
| put something in the database | `given.member("alice")` and the other methods of `Given...` |
| create a committee and one of its groups | `given.group("digit25", given.committee("digit"))` |
| make something old, odd or broken | `db.update("UPDATE ...")` |
| be someone | `signIn(alice)`, `signedInEarlier(alice)`, `browser()` for nobody, `with(key)` for a program |
| call an RPC | `browser.rpc(PostServiceRpc.class).getPost(...)` |
| open a page, send a form, call the API | `browser.get`, `post`, `getJson`, `postJson` |
| see why a call was refused | `refused(() -> ...)`: `code()`, `text()`, `fields()`, `location()` |
| read mail | `mailTo(email)`, `lastMailTo(email).token()`; break the server with `mailServer` |
| run a scheduled job | `jobs.removeExpiredLinks()`; jobs never run by themselves |
| see that nothing changed | compare `everythingStored()`, or use `count("g_post")` |
| see that nothing about someone is left | `tablesWith(alice.id())` |
| compare the JSON of the API | `assertThat(page.body()).isEqualTo(json(readable, id))`, `values(body, "cid")` |
| see that more rows need no more queries | `withinQueries(9, () -> ...)` with one row and with many |

## At the same time

`hold` opens another transaction and keeps its lock. The call is started, gets stuck on the lock, and
goes on after the change. This is how it goes every time, without a `Thread.sleep`:

```java
var refused = refused(() ->
    hold(alice).during(() -> save(form), other -> other.update("DELETE FROM g_user")));
```

Two calls that come one right after the other:

```java
var calls = hold(alice).inOrder(() -> save(first), () -> save(second));
assertThat(calls).extracting(Background::outcome).containsExactly("done", "aborted");
```

To see that a change is undone when a later step fails, make that step fail:

```java
try (var _ = failing("INSERT ON g_notification_outbox")) { ... }
```

## How it should read

- The package is the feature and a class is one page or idea of it, at most about 350 lines.
- The name says what is true, as a sentence. One test shows one behaviour, in three paragraphs:
  the starting point, what happens, what is expected.
- Expect what the user sees, word for word, and that a refusal changed nothing.
- `web/WhoMayCallTest` tries every RPC as every kind of user. Only test access that depends on data,
  such as the own group.
- A rule with many cases that needs no database gets a plain unit test, as in `platform`.
- Long requests go into small methods at the bottom of the class, or into a class of the package.
