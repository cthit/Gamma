package it.chalmers.gamma.adapter.secondary.jpa.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertSame;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.image.domain.ImageUri;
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
import java.util.function.Consumer;
import org.junit.jupiter.api.Test;
import org.springframework.transaction.annotation.AnnotationTransactionAttributeSource;
import org.springframework.transaction.interceptor.TransactionAttribute;

/**
 * A group's image is written with the group locked, and whether it may be written is checked with
 * the group as it is once locked, in the same transaction: a member removed after they started
 * changing it is refused, and nothing is written.
 *
 * <p>There is no database here, so the lock itself and the rollback of the new version are not
 * seen: these tests check the order of the steps, and that a refusal leaves the transactional
 * method as an exception that its transaction rolls back for.
 */
class GroupImagesRepositoryTest {

  private final UUID group = UUID.randomUUID();
  private final List<String> events = new ArrayList<>();
  private final GroupImagesEntity images = new GroupImagesEntity();

  /** The group's version once the image is written. */
  private final int groupVersion = 8;

  /** The group as it is once locked. */
  private final Group locked =
      new Group(
          new GroupId(this.group),
          this.groupVersion,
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

  {
    this.images.groupId = this.group;
  }

  @Test
  void theChangeIsCheckedOnceTheGroupIsLocked() throws Exception {
    this.images.bannerUri = "old.png";

    GroupRepository.ImageChange change =
        adapter()
            .setBannerUri(
                new GroupId(this.group),
                Optional.of(new ImageUri("new.png")),
                locked -> {
                  assertSame(this.locked, locked);
                  this.events.add("check");
                });

    assertEquals(
        List.of("increase version", "read group", "check", "save images", "read version"),
        this.events);
    assertEquals("new.png", this.images.bannerUri);
    assertEquals(Optional.of(new ImageUri("old.png")), change.replaced());
    // What the change wrote, read in its transaction, not the group read again after it.
    assertEquals(Optional.of(new ImageUri("new.png")), change.image());
    assertEquals(this.groupVersion, change.groupVersion());
  }

  @Test
  void aRefusedChangeWritesNothing() {
    this.images.avatarUri = "old.png";

    assertThrows(
        Refused.class,
        () ->
            adapter()
                .setAvatarUri(
                    new GroupId(this.group),
                    Optional.empty(),
                    locked -> {
                      throw new Refused();
                    }));

    // The transaction that the exception rolls back undoes the new version too.
    assertEquals(List.of("increase version", "read group"), this.events);
    assertEquals("old.png", this.images.avatarUri);
  }

  /**
   * The refusal that ImageFacade makes, of someone who may no longer change the group's images,
   * leaves the method that increased the version as it is: an exception that its transaction rolls
   * back for, so that the new version is undone with everything else.
   */
  @Test
  void aRefusalRollsBackTheTransactionThatIncreasedTheVersion() throws Exception {
    AccessGuard.AccessDeniedException refusal = new AccessGuard.AccessDeniedException();

    for (boolean avatar : List.of(true, false)) {
      this.events.clear();
      Consumer<Group> refuse =
          locked -> {
            throw refusal;
          };
      RuntimeException thrown =
          assertThrows(
              RuntimeException.class,
              () -> {
                if (avatar) {
                  adapter().setAvatarUri(new GroupId(this.group), Optional.empty(), refuse);
                } else {
                  adapter().setBannerUri(new GroupId(this.group), Optional.empty(), refuse);
                }
              });

      assertSame(refusal, thrown);
      assertEquals(List.of("increase version", "read group"), this.events);
      TransactionAttribute transaction =
          new AnnotationTransactionAttributeSource()
              .getTransactionAttribute(
                  GroupRepositoryAdapter.class.getMethod(
                      avatar ? "setAvatarUri" : "setBannerUri",
                      GroupId.class,
                      Optional.class,
                      Consumer.class),
                  GroupRepositoryAdapter.class);
      assertNotNull(transaction, "The image is written in a transaction");
      assertTrue(transaction.rollbackOn(thrown), "A refusal rolls the transaction back");
    }
  }

  private static class Refused extends RuntimeException {}

  private GroupRepositoryAdapter adapter() {
    GroupJpaRepository groups =
        proxy(
            GroupJpaRepository.class,
            (name, args) -> {
              assertEquals(this.group, args[0]);
              return switch (name) {
                case "increaseVersion" -> {
                  this.events.add("increase version");
                  yield 1;
                }
                case "findById" -> {
                  this.events.add("read group");
                  yield Optional.of(new GroupEntity());
                }
                case "findVersion" -> {
                  this.events.add("read version");
                  yield Optional.of(this.groupVersion);
                }
                default -> throw new AssertionError(name);
              };
            });
    GroupImagesJpaRepository groupImages =
        proxy(
            GroupImagesJpaRepository.class,
            (name, args) ->
                switch (name) {
                  case "findById" -> Optional.of(this.images);
                  case "save" -> {
                    this.events.add("save images");
                    yield args[0];
                  }
                  default -> throw new AssertionError(name);
                });
    GroupEntityConverter converter =
        new GroupEntityConverter(null, null, null) {
          @Override
          public Group toDomain(GroupEntity entity) {
            return GroupImagesRepositoryTest.this.locked;
          }
        };
    return new GroupRepositoryAdapter(groups, converter, null, null, null, null, null, groupImages);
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
