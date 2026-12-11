package it.chalmers.gamma.adapter.secondary.jpa.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.adapter.secondary.jpa.supergroup.SuperGroupJpaRepository;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.group.domain.EmailPrefix;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.post.domain.Order;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.domain.Name;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A group or post is saved only while its stored version is still the one the change was made from,
 * read with its row locked: a change that another transaction commits after the row was read, such
 * as a member renaming their post, is never undone unseen.
 */
class StaleSavesRepositoryTest {

  private final UUID id = UUID.randomUUID();
  private final List<String> events = new ArrayList<>();

  /** The version stored now, which another transaction may have increased since it was read. */
  private int stored = 0;

  /** Whether the row is gone: deleted since it was read, or never saved. */
  private boolean deleted = false;

  @Test
  void aGroupChangedAfterItWasReadIsStale() {
    // Read at version 0, then a member renamed their post, which made it 1.
    this.stored = 1;

    assertThrows(StaleDomainObjectException.class, () -> groups().save(group(0)));
    assertEquals(List.of("lock"), this.events);
  }

  @Test
  void aGroupIsLockedBeforeItIsReadAndSaved() {
    groups().save(group(0));

    assertEquals(List.of("lock", "find", "save"), this.events);
  }

  /**
   * A group deleted after it was read is gone when it is locked. The change is stale, like any
   * other made meanwhile, rather than an internal error, and the group isn't made again.
   */
  @Test
  void aGroupDeletedAfterItWasReadIsStale() {
    this.deleted = true;

    assertThrows(StaleDomainObjectException.class, () -> groups().save(group(1)));
    assertEquals(List.of("lock"), this.events);
  }

  @Test
  void aNewGroupHasNoRowToLock() {
    this.deleted = true;

    groups().save(group(0));

    assertEquals(List.of("lock", "find", "save"), this.events);
  }

  @Test
  void aPostChangedAfterItWasReadIsStale() {
    this.stored = 1;

    assertThrows(StaleDomainObjectException.class, () -> posts().save(post(this.id, 0)));
    assertEquals(List.of("lock " + this.id), this.events);
  }

  @Test
  void aPostIsLockedBeforeItIsReadAndSaved() {
    posts().save(post(this.id, 0));

    assertEquals(List.of("lock " + this.id, "find", "save"), this.events);
  }

  @Test
  void aPostDeletedAfterItWasReadIsStale() {
    this.deleted = true;

    assertThrows(StaleDomainObjectException.class, () -> posts().save(post(this.id, 1)));
    assertEquals(List.of("lock " + this.id), this.events);
  }

  /**
   * Posts saved together, such as when they are ordered, are locked in the order of their ids
   * whatever order they come in: two saves that locked the same posts in different orders could
   * each wait for the other.
   */
  @Test
  void postsSavedTogetherAreLockedInTheOrderOfTheirIds() {
    List<UUID> ids =
        List.of(UUID.randomUUID(), UUID.randomUUID(), UUID.randomUUID()).stream().sorted().toList();

    posts().saveAll(List.of(post(ids.get(2), 0), post(ids.get(0), 0), post(ids.get(1), 0)));

    assertEquals(
        List.of(
            "lock " + ids.get(0),
            "find",
            "lock " + ids.get(1),
            "find",
            "lock " + ids.get(2),
            "find",
            "save " + ids.get(0),
            "save " + ids.get(1),
            "save " + ids.get(2)),
        this.events);
  }

  private GroupRepositoryAdapter groups() {
    GroupJpaRepository groups =
        proxy(
            GroupJpaRepository.class,
            (name, args) ->
                switch (name) {
                  case "lockVersion" -> {
                    this.events.add("lock");
                    yield this.deleted ? Optional.empty() : Optional.of(this.stored);
                  }
                  case "findById" -> {
                    this.events.add("find");
                    if (this.deleted) {
                      yield Optional.empty();
                    }
                    // As it was read, before the change committed.
                    GroupEntity entity = new GroupEntity();
                    entity.id = this.id;
                    yield Optional.of(entity);
                  }
                  case "saveAndFlush" -> {
                    this.events.add("save");
                    yield args[0];
                  }
                  default -> throw new AssertionError(name);
                });
    SuperGroupJpaRepository superGroups =
        proxy(SuperGroupJpaRepository.class, (name, args) -> null);
    return new GroupRepositoryAdapter(groups, null, null, null, superGroups, null, null, null);
  }

  private PostRepositoryAdapter posts() {
    PostJpaRepository posts =
        proxy(
            PostJpaRepository.class,
            (name, args) ->
                switch (name) {
                  case "lockVersion" -> {
                    this.events.add("lock " + args[0]);
                    yield this.deleted ? Optional.empty() : Optional.of(this.stored);
                  }
                  case "findById" -> {
                    this.events.add("find");
                    UUID id = (UUID) args[0];
                    yield this.deleted ? Optional.empty() : Optional.of(new PostEntity(id));
                  }
                  case "saveAndFlush" -> {
                    this.events.add("save");
                    yield args[0];
                  }
                  case "saveAll" -> {
                    for (Object post : (Iterable<?>) args[0]) {
                      this.events.add("save " + ((PostEntity) post).getId());
                    }
                    yield args[0];
                  }
                  default -> throw new AssertionError(name);
                });
    return new PostRepositoryAdapter(posts, null, null);
  }

  private Group group(int version) {
    return new Group(
        new GroupId(this.id),
        version,
        new Name("digit25"),
        new PrettyName("digIT 25"),
        Optional.empty(),
        new SuperGroup(
            new SuperGroupId(UUID.randomUUID()),
            0,
            new Name("digit"),
            new PrettyName("digIT"),
            new SuperGroupType("committee"),
            new Text("", "")),
        List.of(),
        Optional.empty(),
        Optional.empty(),
        Instant.now());
  }

  private Post post(UUID id, int version) {
    return new Post(
        new PostId(id),
        version,
        new Text("Ordförande", "Chairman"),
        new EmailPrefix("chair"),
        new Order(0));
  }

  @FunctionalInterface
  private interface Handler {
    Object handle(String method, Object[] args);
  }

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, Handler handler) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> handler.handle(method.getName(), args));
  }
}
