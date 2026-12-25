package it.chalmers.gamma.signin;
import it.chalmers.gamma.people.UnencryptedPassword;


import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.people.JdbcProfileQueries;
import it.chalmers.gamma.people.SessionState;
import it.chalmers.gamma.signin.PasswordResetRepository;
import it.chalmers.gamma.signin.PasswordResetToken;
import it.chalmers.gamma.signin.SignInConfirmation.Verification;
import it.chalmers.gamma.signin.methods.SignInMethodsFacade;
import it.chalmers.gamma.testing.IdentityFixture;
import java.util.List;
import org.junit.jupiter.api.*;

class SignInSettingsTest extends IdentityFixture {
  private SignInMethodsFacade facade;

  @Override
  protected void configure() {
    super.configure();
    context.register(
        SignInMethodsFacade.class,
        SignInSettings.class,
        SignInConfirmation.class,
        JdbcProfileQueries.class);
  }

  @BeforeEach
  void prepare() {
    facade = context.getBean(SignInMethodsFacade.class);
    signIn(user);
  }

  @Test
  void aUserWithoutAPasswordCanNotStartOrFinishAnAuthenticatorAppSetup() {
    assertUnavailable();
  }

  @Test
  void totpRequiresAStoredOrNewRecoveryKey() {
    context
        .getBean(CredentialRepository.class)
        .setPassword(user, new UnencryptedPassword("password1337"));
    assertThrows(
        SignInMethodsFacade.RecoveryKeyRequiredException.class,
        () -> facade.enableTotp(TotpCodes.generateSecret(), 1, null));
  }

  @Test
  void anAdminCanNotSetUpAnAuthenticatorAppOrRecoveryKey() {
    context
        .getBean(CredentialRepository.class)
        .setPassword(admin, new UnencryptedPassword("password1337"));
    signIn(admin);
    assertUnavailable();
    assertThrows(
        SignInMethodsFacade.RecoveryKeyUnavailableException.class,
        () -> facade.replaceRecoveryKey(RecoveryKey.generate()));
    assertThrows(
        SignInMethodsFacade.RecoveryKeyUnavailableException.class,
        () -> facade.disableEmailRecovery(RecoveryKey.generate()));
  }

  @Test
  void emailRecoveryCannotBeEnabledBeforeVerifyingAnAddress() {
    context.getBean(RecoverySettings.class).requireEmailRecoveryVerification(user);
    assertThrows(
        SignInMethodsFacade.RecoveryEmailUnverifiedException.class, facade::enableEmailRecovery);
  }

  @Test
  void aResetLinkRequestedBeforeEmailRecoveryWasTurnedOffStaysUnusableAfterItIsTurnedOnAgain()
      throws Exception {
    var resets = context.getBean(PasswordResetRepository.class);
    var link = PasswordResetToken.generate();
    resets.issue(user, link, PasswordResetRepository.Purpose.EMAIL);
    queue(Flow.PASSWORD_RESET, user);
    facade.disableEmailRecovery(RecoveryKey.generate());
    assertEquals(0, queued());
    facade.enableEmailRecovery();
    assertTrue(resets.getUserOfValidToken(link).isEmpty());
    assertThrows(
        PasswordResetRepository.TokenNotFoundRuntimeException.class, () -> resets.useToken(link));
  }

  @Test
  void signInSettingsLoadOnlyTheAccountAndAllItsPasskeyMetadataInOneQuery() {
    var settings = context.getBean(SignInSettings.class);
    var first = withinQueries(1, settings::mine);
    assertTrue(first.passkeys().isEmpty());
    assertTrue(first.emailRecovery());
    assertFalse(first.isAdmin());
    assertFalse(first.hasPassword());
    assertFalse(first.hasRecoveryKey());
    assertThrows(AccessGuard.AccessDeniedException.class, () -> settings.forUser(admin.value()));

    context.getBean(RecoveryKeyRepository.class).save(user, RecoveryKey.generate());
    context.getBean(RecoverySettings.class).requireEmailRecoveryVerification(user);
    db.update(
        "INSERT INTO user_entities(id,name) VALUES ('alice',?),('bruno',?)",
        user.value().toString(),
        hidden.value().toString());
    db.update(
        """
         INSERT INTO user_credentials(credential_id,user_entity_user_id,public_key,backup_eligible,backup_state,label)
         VALUES ('first','alice','test',false,false,'Phone'),('second','alice','test',false,false,'Laptop'),
               ('other','bruno','test',false,false,'Private')
        """);
    var mine = withinQueries(1, settings::mine);
    assertEquals(List.of("Phone", "Laptop"), mine.passkeys().stream().map(Passkey::label).toList());
    assertTrue(mine.hasRecoveryKey());
    assertFalse(mine.emailRecovery());
    assertTrue(mine.recoveryEmailUnverified());
    signIn(admin);
    assertEquals(mine, withinQueries(1, () -> settings.forUser(user.value())));
    var administrator = withinQueries(1, settings::mine);
    assertTrue(administrator.isAdmin());
    assertFalse(administrator.emailRecovery());
    actors.signOut();
    assertThrows(AccessGuard.AccessDeniedException.class, settings::mine);
  }

  @Test
  void anAdminAddingTheFirstPasskeyNeedsAFreshAuthenticatorCode() {
    var methods =
        new SignInRequirements.UserSignInMethods(
            admin, true, true, false, true, false, false, new SessionState(0, null));
    var earlier =
        new SignInConfirmation.Factors(Verification.RECENT, false, Verification.EARLIER, false);
    var confirmed =
        new SignInConfirmation.Factors(Verification.RECENT, false, Verification.RECENT, false);
    assertEquals(
        SignInConfirmation.Challenge.TOTP, SignInConfirmation.decide("admin", methods, earlier));
    assertInstanceOf(
        SignInConfirmation.Prompt.class, SignInConfirmation.decide("admin", methods, confirmed));
  }

  private void assertUnavailable() {
    assertThrows(SignInMethodsFacade.TotpUnavailableException.class, facade::startTotpSetup);
    assertThrows(
        SignInMethodsFacade.TotpUnavailableException.class,
        () -> facade.enableTotp(TotpCodes.generateSecret(), 1, RecoveryKey.generate()));
  }
}
