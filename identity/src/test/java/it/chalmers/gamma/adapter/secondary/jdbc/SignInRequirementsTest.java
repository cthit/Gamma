package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.signin.JdbcPasskeys;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.JdbcSignInRequirements;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.signin.SignInRequirements.UserSignInMethods;
import it.chalmers.gamma.app.signin.SignInSetup;
import it.chalmers.gamma.app.signin.SignInSetupFacade;
import it.chalmers.gamma.app.signin.domain.Passkey;
import it.chalmers.gamma.app.signin.domain.RecoveryKey;
import it.chalmers.gamma.app.signin.domain.RecoveryKeyRepository;
import it.chalmers.gamma.app.signin.domain.SignInState;
import it.chalmers.gamma.app.user.AccountRevocations;
import it.chalmers.gamma.app.user.domain.CredentialRepository;
import it.chalmers.gamma.app.user.domain.SessionStart;
import it.chalmers.gamma.app.user.domain.SessionState;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Instant;
import java.util.*;
import java.util.UUID;
import org.junit.jupiter.api.*;

class SignInRequirementsTest extends IdentityFixture {
  private CredentialRepository credentials;
  private AccountRevocations revocations;

  @Override
  protected void configure() {
    super.configure();
    context.register(SignInSetup.class);
  }

  @BeforeEach
  void start() {
    credentials = context.getBean(CredentialRepository.class);
    revocations = context.getBean(AccountRevocations.class);
  }

  @Test
  void setupReadsOnlyAnActiveAccountsLoginAndDisplayName() {
    var profiles = context.getBean(SignInSetupFacade.Profiles.class);
    assertEquals(
        Optional.of(new SignInSetupFacade.Profile("alice", "alice")),
        withinQueries(1, () -> profiles.setupProfile(user)));
    assertTrue(profiles.setupProfile(hidden).isEmpty());
    assertTrue(profiles.setupProfile(UserId.generate()).isEmpty());
  }

  private record Setup(
      UUID userId,
      Instant startedAt,
      long generation,
      Actor.Setup.Reason setupReason,
      boolean isExpired)
      implements Actor.Setup {
    Setup(SessionStart start, Reason reason) {
      this(start.userId().value(), start.startedAt(), start.generation(), reason, false);
    }
  }

  @Test
  void setupIsBoundToTheGenerationCapturedUnderLockEvenWithAFutureCutoff() {
    var policy = context.getBean(SignInSetup.class);
    db.update(
        "UPDATE g_user SET sessions_revoked_at=now()+INTERVAL '1 day' WHERE user_id=?",
        user.value());
    var first = new Setup(revocations.resetSignIn(user), Actor.Setup.Reason.EMAIL);
    assertTrue(first.startedAt().isBefore(credentials.sessions(user).revokedAt()));
    assertTrue(withinQueries(1, () -> policy.isAllowed(first)));
    var second = new Setup(revocations.resetSignIn(user), Actor.Setup.Reason.EMAIL);
    assertEquals(first.generation() + 1, second.generation());
    assertTrue(policy.progress(first).isEmpty());
    assertTrue(policy.isAllowed(second));
    revocations.setLocked(user, true);
    revocations.setLocked(user, false);
    assertFalse(policy.isAllowed(second));
  }

  @Test
  void setupUsesTheReplacementKeyEvenWhenItsCreationTimePrecedesTheSetupClock() {
    var keys = context.getBean(RecoveryKeyRepository.class);
    var policy = context.getBean(SignInSetup.class);
    db.update("UPDATE g_user SET email_recovery=false WHERE user_id=?", user.value());
    keys.save(user, RecoveryKey.generate());
    var setup = new Setup(revocations.resetSignIn(user), Actor.Setup.Reason.RECOVERY_KEY);
    assertEquals(
        SignInState.Setup.NEEDS_KEY,
        withinQueries(2, () -> policy.progress(setup)).orElseThrow().step());
    var next = RecoveryKey.generate();
    keys.save(user, next);
    db.update(
        "UPDATE g_user_recovery_key SET created_at=now()-INTERVAL '1 day' WHERE user_id=?",
        user.value());
    assertEquals(SignInState.Setup.CHOOSE_METHOD, policy.progress(setup).orElseThrow().step());
    policy.retireUsedKey(setup);
    assertTrue(keys.matches(user, next));
  }

  @Test
  void oneAccountSnapshotReflectsTheCurrentSignInRequirements() {
    var requirements = context.getBean(JdbcSignInRequirements.class);
    assertTrue(requirements.of("anonymous").isEmpty());
    assertTrue(requirements.find(UserId.generate()).isEmpty());
    assertEquals(
        new UserSignInMethods(
            user, false, false, false, false, true, false, new SessionState(0, null)),
        withinQueries(1, () -> requirements.find(user)).orElseThrow());
    db.update("INSERT INTO g_admin_user(user_id,created_at) VALUES (?,now())", user.value());
    db.update("INSERT INTO user_entities(id,name) VALUES ('entity',?)", user.value().toString());
    db.update(
        "INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label) VALUES ('key','entity','test',false,false,'Test')");
    db.update(
        "INSERT INTO g_user_totp(user_id,secret,last_used_time_step,created_at) VALUES (?,'test',0,now())",
        user.value());
    db.update(
        "UPDATE g_user SET password='{bcrypt}$test', email_recovery_requires_verification=true, locked=true,sessions_revoked_at=now() WHERE user_id=?",
        user.value());
    var revoked = credentials.sessions(user).revokedAt();
    assertEquals(
        new UserSignInMethods(
            user, true, true, true, true, false, true, new SessionState(1, revoked)),
        withinQueries(1, () -> requirements.of(user.value().toString())).orElseThrow());
    assertFalse(requirements.find(hidden).orElseThrow().hasPasskey());
  }

  @Test
  void passkeyMetadataAndRemovalAreScopedToTheCredentialOwner() {
    var passkeys = context.getBean(JdbcPasskeys.class);
    db.update(
        "INSERT INTO user_entities(id,name) VALUES ('alice',?),('bruno',?)",
        user.value().toString(),
        hidden.value().toString());
    db.update(
        """
        INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label)
        VALUES ('phone','alice','test',false,false,'Phone'),('laptop','alice','test',false,false,'Laptop'),
           ('other','bruno','test',false,false,'Other')
        """);
    assertTrue(withinQueries(1, () -> passkeys.hasAny(user)));
    assertEquals(
        List.of(
            new Passkey("laptop", "Laptop", null, null), new Passkey("phone", "Phone", null, null)),
        withinQueries(1, () -> passkeys.getAll(user)));
    assertFalse(passkeys.delete(user, "other"));
    assertTrue(withinQueries(1, () -> passkeys.delete(user, "laptop")));
    assertFalse(passkeys.delete(user, "laptop"));
    passkeys.deleteAll(user);
    assertTrue(passkeys.getAll(user).isEmpty());
    assertFalse(passkeys.hasAny(user));
    assertEquals(List.of(new Passkey("other", "Other", null, null)), passkeys.getAll(hidden));
  }

  @Test
  void aPasswordlessAccountNeverMatchesAPassword() {
    assertFalse(credentials.checkPassword(user, "testing a password"));
  }
}
