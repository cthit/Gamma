package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.IdentityFixture;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.JdbcDeletionClients;
import it.chalmers.gamma.adapter.secondary.jdbc.user.JdbcSessionCleanupQueue;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.datadeletion.DataDeletionRecorder;
import it.chalmers.gamma.app.mail.domain.MailPurpose.Flow;
import it.chalmers.gamma.app.user.domain.*;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeRepository;
import it.chalmers.gamma.app.user.emailchange.domain.EmailChangeToken;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import java.util.List;
import java.util.OptionalInt;
import org.junit.jupiter.api.*;

class UserAdministrationTest extends IdentityFixture {
  private UserAdministration facade;
  private PasswordResetRepository resets;
  private EmailChangeRepository emailChanges;
  private RecoverySettings settings;
  private PasswordResetToken reset;
  private EmailChangeToken change;

  @Override
  protected void configure() {
    super.configure();
    context.register(
        UserAdministration.class,
        AccountRemoval.class,
        JdbcDeletionClients.class,
        DataDeletionRequestRepositoryAdapter.class,
        DataDeletionRecorder.class,
        JdbcSessionCleanupQueue.class);
    context.registerBean(
        MeFacade.class,
        () ->
            new MeFacade(
                context.getBean(AccessGuard.class),
                context.getBean(UserRepository.class),
                null,
                null,
                null));
  }

  @BeforeEach
  void prepare() {
    signIn(admin);
    facade = context.getBean(UserAdministration.class);
    resets = context.getBean(PasswordResetRepository.class);
    emailChanges = context.getBean(EmailChangeRepository.class);
    settings = context.getBean(RecoverySettings.class);
    reset = PasswordResetToken.generate();
    resets.issue(user, reset, PasswordResetRepository.Purpose.EMAIL);
    change = emailChanges.create(user, new Email("changed@example.org"));
    queue(Flow.EMAIL_CHANGE, user);
    queue(Flow.PASSWORD_RESET, user);
  }

  private UserAdministration.NewUser account(String cid, String email) {
    return new UserAdministration.NewUser(
        "password1337", "Tuna", "Jim", "Halpert", email, 2020, cid, "EN");
  }

  @Test
  void administrativeWritesRequireAnActiveAdministratorAndCurrentSession() {
    var candidate = account("jhalpert", "jim@example.org");
    current = false;
    assertThrows(AccessGuard.AccessDeniedException.class, () -> facade.createUser(candidate));
    assertThrows(
        AccessGuard.AccessDeniedException.class, () -> facade.setLocked(user.value(), true));
    assertThrows(AccessGuard.AccessDeniedException.class, () -> facade.deleteUser(user.value()));
    current = true;
    context.getBean(AdminRepository.class).setAdmin(admin, false);
    assertThrows(AccessGuard.AccessDeniedException.class, () -> facade.createUser(candidate));
    var accounts = context.getBean(AccountLookup.class);
    assertTrue(accounts.findId(new Cid("jhalpert")).isEmpty());
    assertEquals(user, accounts.findId(new Cid("alice")).orElseThrow());
    assertUnchanged();
  }

  @Test
  void creationReportsTheCorrectFieldEvenForHiddenAccounts() {
    var created = facade.createUser(account("jhalpert", "Jim@example.org"));
    var accounts = context.getBean(AccountLookup.class);
    assertEquals(new UserId(created), accounts.findId(new Email("jim@example.org")).orElseThrow());
    assertThrows(
        UserAdministration.EmailNotUniqueException.class,
        () -> facade.createUser(account("another", "BRUNO@example.org")));
    assertThrows(
        UserAdministration.CidNotUniqueException.class,
        () -> facade.createUser(account("jhalpert", "other@example.org")));
    assertTrue(accounts.findId(new Email("other@example.org")).isEmpty());
  }

  @Test
  void editingTheEmailRequiresRecentConfirmation() {
    recent = false;
    assertThrows(AccessGuard.AccessDeniedException.class, () -> update("new@example.org"));
    assertUnchanged();
  }

  @Test
  void anAdministrativeEditRequiresACurrentSessionAndActiveAdministrator() {
    current = false;
    assertThrows(AccessGuard.AccessDeniedException.class, () -> update("alice@example.org"));
    current = true;
    context.getBean(AdminRepository.class).setAdmin(admin, false);
    assertThrows(AccessGuard.AccessDeniedException.class, () -> update("new@example.org"));
    assertUnchanged();
  }

  @Test
  void changingTheEmailRequiresVerificationAndDropsPendingEmailChanges() {
    update("new@example.org");
    assertEquals("new@example.org", email());
    assertTrue(settings.emailRecoveryRequiresVerification(user));
    assertLinksWithdrawn();
    assertEquals(List.of(new EmailChangedByAdmin(user, new Email("alice@example.org"))), events);
  }

  @Test
  void aLockedAccountStillOwnsItsEmail() {
    assertThrows(
        UserAdministration.EmailNotUniqueException.class, () -> update("Bruno@Example.org"));
    assertUnchanged();
  }

  @Test
  void changingOnlyTheSpellingPreservesVerificationButWithdrawsOldMail() {
    recent = false;
    update("Alice@Example.org");
    assertEquals("Alice@Example.org", email());
    assertLinksWithdrawn();
    assertTrue(settings.isEmailRecoveryEnabled(user));
    assertTrue(events.isEmpty());
  }

  @Test
  void unchangedAddressKeepsPendingMail() {
    recent = false;
    update("alice@example.org");
    assertUnchanged();
  }

  @Test
  void correctingAnAddressKeepsAnAdminIssuedLink() {
    resets.issue(user, reset, PasswordResetRepository.Purpose.ADMIN_RECOVERY);
    update("new@example.org");
    assertEquals(user, resets.getUserOfValidAdminRecoveryToken(reset).orElseThrow());
  }

  private void assertUnchanged() {
    assertEquals("alice@example.org", email());
    assertTrue(settings.isEmailRecoveryEnabled(user));
    assertEquals(user, resets.getUserOfValidToken(reset).orElseThrow());
    assertTrue(emailChanges.get(change, user).isPresent());
    assertEquals(2, queued());
    assertTrue(events.isEmpty());
  }

  @Test
  void anEditLoadedBeforeTheAccountChangedIsRefusedWithoutOverwritingIt() throws Exception {
    int loaded = version();
    context
        .getBean(UserRepository.class)
        .setEmail(user, new Email("alice@example.org"), new Email("verified@example.org"));
    assertThrows(
        StaleDomainObjectException.class,
        () -> update("alice@example.org", OptionalInt.of(loaded)));
    assertEquals("verified@example.org", email());
    assertTrue(events.isEmpty());
    update("verified@example.org", OptionalInt.of(version()));
    assertEquals(
        "Target",
        db.queryForObject("SELECT nick FROM g_user WHERE user_id=?", String.class, user.value()));
    update("verified@example.org");
    assertEquals("verified@example.org", email());
  }

  @Test
  void aProfileFormOpenedBeforeAnAdministratorsCorrectionCannotOverwriteIt() {
    int opened = version();
    update("alice@example.org");
    signIn(user);
    var me = context.getBean(MeFacade.class);
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            me.updateMe(new MeFacade.UpdateMe("Mine", "Al", "Ice", "EN", OptionalInt.of(opened))));
    assertEquals("Target", nick());
    me.updateMe(new MeFacade.UpdateMe("Mine", "Tar", "Get", "EN", OptionalInt.of(version())));
    assertEquals("Mine", nick());
    me.updateMe(new MeFacade.UpdateMe("Again", "Tar", "Get", "EN", OptionalInt.empty()));
    assertEquals("Again", nick());
  }

  private String nick() {
    return db.queryForObject("SELECT nick FROM g_user WHERE user_id=?", String.class, user.value());
  }

  private void assertLinksWithdrawn() {
    assertTrue(resets.getUserOfValidToken(reset).isEmpty());
    assertTrue(emailChanges.get(change, user).isEmpty());
    assertEquals(0, queued());
  }

  private String email() {
    return db.queryForObject(
        "SELECT email FROM g_user WHERE user_id=?", String.class, user.value());
  }

  private void update(String email) {
    update(email, OptionalInt.empty());
  }

  private void update(String email, OptionalInt loadedVersion) {
    facade.updateUser(
        new UserAdministration.UpdateUser(
            user.value(), "Target", "Tar", "Get", email, "EN", 2026, loadedVersion));
  }

  private int version() {
    return db.queryForObject(
        "SELECT coalesce(version, 0) FROM g_user WHERE user_id=?", Integer.class, user.value());
  }
}
