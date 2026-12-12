package it.chalmers.gamma.app.admin;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class UsableAdminGuardTest {

  private final FakeAdmins admins = new FakeAdmins();
  private final UsableAdminGuard guard =
      new UsableAdminGuard(this.admins, new AuthenticationExtractor());
  private final UserId target = new UserId(UUID.randomUUID());
  private final UserId actor = new UserId(UUID.randomUUID());

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void refusesAChangeThatLeavesNoUsableAdmin() {
    this.admins.usable = 1;
    UsableAdminGuard.Check check = this.guard.lock();
    this.admins.usable = 0;

    assertThrows(
        UsableAdminGuard.NoUsableAdminLeftException.class, check::assertUsableAdminRemains);
  }

  @Test
  void allowsAChangeThatKeepsAUsableAdmin() {
    this.admins.usable = 2;
    UsableAdminGuard.Check check = this.guard.lock();
    this.admins.usable = 1;

    assertDoesNotThrow(check::assertUsableAdminRemains);
  }

  @Test
  void refusesToDeleteTheLastUsableAdminBeforeDeletingAnything() {
    this.admins.usable = 1;
    this.admins.usableOtherThanTarget = 0;
    UsableAdminGuard.Check check = this.guard.lock();

    assertThrows(
        UsableAdminGuard.NoUsableAdminLeftException.class,
        () -> check.assertUsableAdminRemainsWithout(this.target));
    this.admins.usableOtherThanTarget = 1;
    assertDoesNotThrow(() -> check.assertUsableAdminRemainsWithout(this.target));
  }

  @Test
  void allowsChangesBeforeTheFirstAdminHasAPasskey() {
    this.admins.usable = 0;
    UsableAdminGuard.Check check = this.guard.lock();

    assertDoesNotThrow(check::assertUsableAdminRemains);
    assertDoesNotThrow(() -> check.assertUsableAdminRemainsWithout(this.target));
  }

  @Test
  void locksBeforeCountingTheUsableAdmins() {
    this.guard.lock();

    assertEquals(List.of("lock", "count"), this.admins.calls);
  }

  @Test
  void refusesAnAdminWhoWasDemotedOrLockedWhileWaitingForTheLock() {
    signInAsAdmin();
    this.admins.unlockedAdmin = null;

    assertThrows(AccessGuard.AccessDeniedException.class, this.guard::lockAsAdmin);
    assertEquals(List.of("lock", "count", "isUnlockedAdmin"), this.admins.calls);
  }

  @Test
  void letsAnAdminWhoIsStillOneMakeTheChange() {
    signInAsAdmin();
    this.admins.unlockedAdmin = this.actor;

    assertDoesNotThrow(this.guard::lockAsAdmin);
  }

  @Test
  void refusesAnAdminChangeWithoutASignedInUser() {
    assertThrows(AccessGuard.AccessDeniedException.class, this.guard::lockAsAdmin);
  }

  private void signInAsAdmin() {
    GammaUser user =
        new GammaUser(
            this.actor,
            new Cid("tester"),
            new Nick("Tester"),
            new FirstName("Test"),
            new LastName("User"),
            new AcceptanceYear(2026),
            null,
            null);
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(user, true), null, List.of()));
  }

  private static final class FakeAdmins implements AdminRepository {
    private final List<String> calls = new ArrayList<>();
    private long usable;
    private long usableOtherThanTarget;
    private UserId unlockedAdmin;

    @Override
    public boolean hasAdminOrPendingRecovery() {
      throw new AssertionError();
    }

    @Override
    public void lockAdminChanges() {
      this.calls.add("lock");
    }

    @Override
    public long countUsableAdmins() {
      this.calls.add("count");
      return this.usable;
    }

    @Override
    public long countUsableAdminsOtherThan(UserId userId) {
      return this.usableOtherThanTarget;
    }

    @Override
    public boolean isAdmin(UserId userId) {
      throw new AssertionError();
    }

    @Override
    public boolean isUnlockedAdmin(UserId userId) {
      this.calls.add("isUnlockedAdmin");
      return userId.equals(this.unlockedAdmin);
    }

    @Override
    public void setAdmin(UserId userId, boolean admin) {
      throw new AssertionError();
    }

    @Override
    public List<UserId> getAll() {
      throw new AssertionError();
    }
  }
}
