package it.chalmers.gamma.adapter.secondary.jpa.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.Language;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserExtended;
import it.chalmers.gamma.app.user.domain.UserId;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

/**
 * A user is saved only while their stored version is still the one the change was made from, read
 * with their row locked: a new email confirmed after the user was read is never undone unseen.
 */
class StaleUserSaveRepositoryTest {

  private final UUID id = UUID.randomUUID();
  private final List<String> events = new ArrayList<>();

  /** The stored version: null when there is no such user. */
  private Integer stored = 0;

  @Test
  void aUserChangedAfterTheyWereReadIsStale() {
    // Read at version 0, then a new email was confirmed, which made it 1.
    this.stored = 1;

    assertThrows(StaleDomainObjectException.class, () -> users().save(user(0)));
    assertEquals(List.of("lock"), this.events);
  }

  /**
   * A user deleted after they were read is not created again by the save, also at version 0: users
   * are created with create(), and saving only changes one who is there.
   */
  @Test
  void aUserDeletedAfterTheyWereReadIsStale() {
    this.stored = null;

    assertThrows(StaleDomainObjectException.class, () -> users().save(user(0)));
    assertEquals(List.of("lock"), this.events);
  }

  @Test
  void aUserIsLockedBeforeTheyAreReadAndSaved() {
    users().save(user(0));

    assertEquals(List.of("lock", "find", "save"), this.events);
  }

  private UserRepositoryAdapter users() {
    UserJpaRepository users =
        (UserJpaRepository)
            Proxy.newProxyInstance(
                UserJpaRepository.class.getClassLoader(),
                new Class<?>[] {UserJpaRepository.class},
                (proxy, method, args) ->
                    switch (method.getName()) {
                      case "lockVersion" -> {
                        this.events.add("lock");
                        yield Optional.ofNullable(this.stored);
                      }
                      case "findById" -> {
                        this.events.add("find");
                        // As they were read, before the change committed.
                        UserEntity entity = new UserEntity();
                        entity.id = this.id;
                        yield Optional.of(entity);
                      }
                      case "saveAndFlush" -> {
                        this.events.add("save");
                        yield args[0];
                      }
                      default -> throw new AssertionError(method.getName());
                    });
    return new UserRepositoryAdapter(users, null, null, null, null, null, null, null);
  }

  private GammaUser user(int version) {
    return new GammaUser(
        new UserId(this.id),
        new Cid("jhalpert"),
        new Nick("Big Tuna"),
        new FirstName("Jim"),
        new LastName("Halpert"),
        new AcceptanceYear(2020),
        Language.EN,
        new UserExtended(new Email("jim@example.com"), version, false, null));
  }
}
