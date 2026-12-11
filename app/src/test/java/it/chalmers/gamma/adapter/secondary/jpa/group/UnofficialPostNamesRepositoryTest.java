package it.chalmers.gamma.adapter.secondary.jpa.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.user.domain.UserId;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * Each unofficial post name is only written while it is still the name the member started from,
 * after the group is locked by increasing its version.
 */
class UnofficialPostNamesRepositoryTest {

  private final UUID group = UUID.randomUUID();
  private final UUID me = UUID.randomUUID();
  private final UUID chairman = UUID.randomUUID();
  private final UUID treasurer = UUID.randomUUID();

  /** The names of my memberships, by post: "" for none. */
  private final Map<UUID, String> names = new HashMap<>();

  private final List<String> events = new ArrayList<>();
  private boolean groupExists = true;

  /** The group's version once its names are changed. */
  private final int groupVersion = 5;

  @Test
  void onlyTheNamesChangedAreWritten() throws Exception {
    this.names.put(this.chairman, "Chairman");
    this.names.put(this.treasurer, "Money man");

    OptionalInt version =
        adapter()
            .changeUnofficialPostNames(
                new GroupId(this.group),
                new UserId(this.me),
                List.of(change(this.chairman, "Chairman", "Big boss")));

    assertEquals(Map.of(this.chairman, "Big boss", this.treasurer, "Money man"), this.names);
    assertEquals(OptionalInt.of(this.groupVersion), version);
    // The group is locked and gets a new version before any name is written.
    assertEquals(List.of("increase version", "update " + this.chairman), this.events);
  }

  /**
   * The memberships are locked as they are written, so they are written in a fixed order: two saves
   * that locked the same ones in different orders could each wait for the other.
   */
  @Test
  void theNamesAreWrittenInTheOrderOfTheirPostsIds() throws Exception {
    this.names.put(this.chairman, "");
    this.names.put(this.treasurer, "");
    List<UUID> byId = List.of(this.chairman, this.treasurer).stream().sorted().toList();

    adapter()
        .changeUnofficialPostNames(
            new GroupId(this.group),
            new UserId(this.me),
            List.of(change(byId.get(1), "", "Second"), change(byId.get(0), "", "First")));

    assertEquals(
        List.of("increase version", "update " + byId.get(0), "update " + byId.get(1)), this.events);
  }

  @Test
  void noChangeLeavesTheGroupAsItIs() throws Exception {
    OptionalInt version =
        adapter()
            .changeUnofficialPostNames(new GroupId(this.group), new UserId(this.me), List.of());

    // An admin's edit of the group isn't made stale by it.
    assertEquals(List.of(), this.events);
    assertEquals(OptionalInt.empty(), version);
  }

  @Test
  void aNameChangedMeanwhileIsStale() {
    this.names.put(this.chairman, "Head honcho");

    assertThrows(
        StaleDomainObjectException.class,
        () ->
            adapter()
                .changeUnofficialPostNames(
                    new GroupId(this.group),
                    new UserId(this.me),
                    List.of(change(this.chairman, "Chairman", "Big boss"))));
    assertEquals(Map.of(this.chairman, "Head honcho"), this.names);
  }

  @Test
  void aPostNoLongerHeldIsNotFound() {
    this.names.put(this.chairman, "");

    // The chairman's name is written before the treasurer's turns out to be gone. The facade's
    // transaction rolls it back.
    assertThrows(
        GroupRepository.PostNotFoundRuntimeException.class,
        () ->
            adapter()
                .changeUnofficialPostNames(
                    new GroupId(this.group),
                    new UserId(this.me),
                    List.of(
                        change(this.chairman, "", "Big boss"),
                        change(this.treasurer, "", "Money man"))));
  }

  @Test
  void aGroupThatIsGoneIsNotFound() {
    this.groupExists = false;
    this.names.put(this.chairman, "");

    assertThrows(
        GroupRepository.GroupNotFoundException.class,
        () ->
            adapter()
                .changeUnofficialPostNames(
                    new GroupId(this.group),
                    new UserId(this.me),
                    List.of(change(this.chairman, "", "Big boss"))));
    assertEquals(Map.of(this.chairman, ""), this.names);
  }

  private static GroupRepository.UnofficialPostNameChange change(
      UUID post, String from, String to) {
    return new GroupRepository.UnofficialPostNameChange(
        new PostId(post), from, new UnofficialPostName(to));
  }

  private GroupRepositoryAdapter adapter() {
    GroupJpaRepository groups =
        proxy(
            GroupJpaRepository.class,
            (name, args) -> {
              assertEquals(this.group, args[0]);
              return switch (name) {
                case "increaseVersion" -> {
                  this.events.add("increase version");
                  yield this.groupExists ? 1 : 0;
                }
                case "findVersion" -> Optional.of(this.groupVersion);
                default -> throw new AssertionError(name);
              };
            });
    MembershipJpaRepository memberships =
        proxy(
            MembershipJpaRepository.class,
            (name, args) -> {
              assertEquals(this.group, args[0]);
              assertEquals(this.me, args[2]);
              UUID post = (UUID) args[1];
              return switch (name) {
                case "updateUnofficialPostName" -> {
                  this.events.add("update " + post);
                  if (!this.names.containsKey(post) || !this.names.get(post).equals(args[3])) {
                    yield 0;
                  }
                  this.names.put(post, Objects.requireNonNullElse((String) args[4], ""));
                  yield 1;
                }
                case "isMember" -> this.names.containsKey(post);
                default -> throw new AssertionError(name);
              };
            });
    return new GroupRepositoryAdapter(groups, null, memberships, null, null, null, null, null);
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
