package it.chalmers.gamma.app.signin.domain;

import static it.chalmers.gamma.app.signin.domain.SignInState.*;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.user.domain.UserId;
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
  void onlyAnUnlockedMemberCanStartAdminRecovery() {
    var id = UserId.generate();
    assertTrue(Account.of(true, false).recover(id).isEmpty());
    assertTrue(Account.of(false, true).recover(id).isEmpty());
    var reset = Account.of(false, false).recover(id).orElseThrow();
    assertEquals(id, reset.user());
    var first = reset.start();
    assertTrue(first.setPassword().isEmpty());
    assertTrue(first.registerPasskey().isEmpty());
    var ready = first.saveKey().orElseThrow();
    assertEquals(Password.PASSWORD, ready.setPassword().orElseThrow());
    assertEquals(new Passkeys(1), ready.registerPasskey().orElseThrow());
    assertTrue(ready.saveKey().isEmpty());
  }

  @Test
  void aCompletedSetupCannotBeReopenedByMissingCredentials() {
    for (boolean needsKey : new boolean[] {false, true}) {
      var state = Setup.resume(true, needsKey, false);
      assertTrue(state.registerPasskey().isEmpty());
      assertTrue(state.setPassword().isEmpty());
      assertTrue(state.saveKey().isEmpty());
    }
  }

  @Test
  void emailRecoveryCannotBypassAnAuthenticator() {
    var state = Setup.resume(false, false, true);
    assertEquals(state, Setup.resume(false, true, true).saveKey().orElseThrow());
    assertTrue(state.registerPasskey().isEmpty());
    assertEquals(Password.PASSWORD_AND_TOTP, state.setPassword().orElseThrow());
    assertTrue(Password.PASSWORD.enableTotp(false).isEmpty());
    assertTrue(Password.PASSWORD.enableTotp(true).isPresent());
  }

  @Test
  void aMemberCanExchangeButCannotDropTheirLastKey() {
    assertThrows(IllegalArgumentException.class, () -> new Passkeys(0));
    var two = new Passkeys(2);
    assertTrue(two.replaceLast(true).isEmpty());
    var last = (Passkeys) two.remove(false).orElseThrow();
    assertTrue(last.remove(false).isEmpty());
    assertTrue(last.replaceLast(false).isEmpty());
    assertEquals(Password.PASSWORD, last.replaceLast(true).orElseThrow());
    assertEquals(
        new Administrator(0),
        SignInState.removePasskey(true, 1, () -> fail("Admin")).orElseThrow());
    assertTrue(SignInState.removePasskey(false, 1, () -> false).isEmpty());
    assertEquals(Password.PASSWORD, SignInState.removePasskey(false, 1, () -> true).orElseThrow());
  }

  @Test
  void recoverySettingsRetainTheRequiredFallback() {
    assertTrue(Recovery.enableEmail(true, false).isEmpty());
    assertTrue(Recovery.enableEmail(false, true).orElseThrow().hasKey());
    assertFalse(Recovery.enableEmail(false, false).orElseThrow().hasKey());
    assertTrue(KeyReplacement.issue(true, RecoveryKey.generate()).isEmpty());
    var replacement = KeyReplacement.issue(false, RecoveryKey.generate()).orElseThrow();
    assertFalse(Recovery.disableEmail(replacement).emailEnabled());
  }

  @Test
  void aPasswordChangeNeedsProofOfAPreviousPassword() {
    assertTrue(Password.confirmed(false, () -> fail("No password to check")).isEmpty());
    assertTrue(Password.confirmed(true, () -> false).isEmpty());
    assertTrue(Password.confirmed(true, () -> true).isPresent());
    assertTrue(SignInState.password(true, true).isEmpty());
  }
}
