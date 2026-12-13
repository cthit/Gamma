package it.chalmers.gamma.app.signin.domain;

import static it.chalmers.gamma.app.signin.domain.SignInState.*;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Set;
import org.junit.jupiter.api.Test;

class SignInStateTest {
  @Test
  void onlyFirstPasskeyEnrollmentAllowsAnAdministratorPassword() {
    assertEquals(Requirement.PASSKEY, Requirement.forSession(true, true, true, false));
    assertEquals(Requirement.PASSKEY, Requirement.forSession(true, false, false, true));
    assertEquals(Requirement.PASSWORD_AND_TOTP, Requirement.forSession(true, true, true, true));
    assertEquals(Requirement.ADMIN_ENROLLMENT, Requirement.forSession(true, true, false, true));
    assertEquals(Requirement.PASSWORD_AND_EMAIL, Requirement.forSession(false, true, false, false));
    assertEquals(Requirement.PASSWORD_AND_TOTP, Requirement.forSession(false, true, true, false));
    assertEquals(Requirement.PASSKEY, Requirement.forSession(false, false, true, false));
  }

  @Test
  void eachRequirementAcceptsItsFactorsInTheOrderTheyAreAskedFor() {
    var passkey = List.of(Factor.PASSKEY);
    var totp = List.of(Factor.PASSWORD, Factor.TOTP);
    var email = List.of(Factor.PASSWORD, Factor.EMAIL);
    var password = List.of(Factor.PASSWORD);
    record Case(
        Requirement requirement,
        boolean hasPasskey,
        Set<Factor> shown,
        List<List<Factor>> accepted) {}
    var cases =
        List.of(
            new Case(Requirement.PASSKEY, false, Set.of(), List.of(passkey)),
            new Case(Requirement.PASSKEY, true, Set.of(Factor.PASSWORD), List.of(passkey)),
            new Case(
                Requirement.PASSKEY, true, Set.of(Factor.PASSWORD, Factor.TOTP), List.of(passkey)),
            new Case(Requirement.PASSWORD_AND_TOTP, false, Set.of(), List.of(totp, passkey)),
            new Case(Requirement.PASSWORD_AND_TOTP, true, Set.of(), List.of(passkey, totp)),
            new Case(
                Requirement.PASSWORD_AND_TOTP,
                true,
                Set.of(Factor.PASSWORD),
                List.of(totp, passkey)),
            new Case(
                Requirement.PASSWORD_AND_TOTP,
                false,
                Set.of(Factor.PASSKEY),
                List.of(passkey, totp)),
            new Case(Requirement.PASSWORD_AND_EMAIL, false, Set.of(), List.of(email, passkey)),
            new Case(Requirement.PASSWORD_AND_EMAIL, true, Set.of(), List.of(passkey, email)),
            new Case(
                Requirement.PASSWORD_AND_EMAIL,
                true,
                Set.of(Factor.PASSWORD),
                List.of(email, passkey)),
            new Case(
                Requirement.PASSWORD_AND_EMAIL,
                false,
                Set.of(Factor.PASSWORD, Factor.TOTP),
                List.of(email, totp, passkey)),
            new Case(
                Requirement.PASSWORD_AND_EMAIL,
                true,
                Set.of(Factor.TOTP),
                List.of(passkey, email, totp)),
            new Case(
                Requirement.PASSWORD_AND_EMAIL,
                false,
                Set.of(Factor.PASSWORD, Factor.EMAIL),
                List.of(email, passkey)),
            new Case(Requirement.ADMIN_ENROLLMENT, false, Set.of(), List.of(password, passkey)),
            new Case(
                Requirement.ADMIN_ENROLLMENT,
                false,
                Set.of(Factor.PASSWORD),
                List.of(password, passkey)));
    for (var c : cases) {
      assertEquals(c.accepted(), c.requirement().accepts(c.hasPasskey(), c.shown()), c.toString());
    }
    for (var requirement : Requirement.values()) {
      for (boolean hasPasskey : new boolean[] {false, true}) {
        var accepted = requirement.accepts(hasPasskey, Set.of());
        assertTrue(accepted.contains(passkey), requirement.toString());
        assertTrue(
            accepted.stream()
                .allMatch(factors -> factors.equals(passkey) || factors.contains(Factor.PASSWORD)),
            requirement.toString());
      }
    }
  }

  @Test
  void onlyAnUnlockedMemberCanStartAdminRecovery() {
    var id = UserId.generate();
    assertTrue(Account.of(true, false).recover(id).isEmpty());
    assertTrue(Account.of(false, true).recover(id).isEmpty());
    var reset = Account.of(false, false).recover(id).orElseThrow();
    assertEquals(id, reset.user());
    var first = Setup.resume(false, true, false);
    assertFalse(first.canSetPassword());
    assertFalse(first.canRegisterPasskey());
    var ready = first.saveKey().orElseThrow();
    assertTrue(ready.canSetPassword());
    assertTrue(ready.canRegisterPasskey());
    assertTrue(ready.saveKey().isEmpty());
  }

  @Test
  void aCompletedSetupCannotBeReopenedByMissingCredentials() {
    for (boolean needsKey : new boolean[] {false, true}) {
      var state = Setup.resume(true, needsKey, false);
      assertFalse(state.canRegisterPasskey());
      assertFalse(state.canSetPassword());
      assertTrue(state.saveKey().isEmpty());
    }
  }

  @Test
  void emailRecoveryCannotBypassAnAuthenticator() {
    var state = Setup.resume(false, false, true);
    assertEquals(state, Setup.resume(false, true, true).saveKey().orElseThrow());
    assertFalse(state.canRegisterPasskey());
    assertTrue(state.canSetPassword());
  }

  @Test
  void aMemberCanExchangeButCannotDropTheirLastKey() {
    var first = new Passkey("first", "My key", null, null);
    var second = new Passkey("second", "Other key", null, null);
    assertFalse(isLastPasskey(List.of(), "first"));
    assertFalse(isLastPasskey(List.of(first, second), "first"));
    assertFalse(isLastPasskey(List.of(first), "another"));
    assertTrue(isLastPasskey(List.of(first), "first"));
    assertFalse(canRemovePasskey(false, 0, () -> fail("No key")));
    assertTrue(canRemovePasskey(true, 1, () -> fail("Admin")));
    assertTrue(canRemovePasskey(false, 2, () -> fail("Another key remains")));
    assertFalse(canRemovePasskey(false, 1, () -> false));
    assertTrue(canRemovePasskey(false, 1, () -> true));
  }

  @Test
  void emailRecoveryReplacesTheKeyOnlyWithoutAnAuthenticator() {
    assertTrue(needsRecoveryKey(false, false));
    assertTrue(needsRecoveryKey(true, false));
    assertTrue(needsRecoveryKey(true, true));
    assertFalse(needsRecoveryKey(false, true));
  }
}
