package it.chalmers.gamma.accounts;
import it.chalmers.gamma.signin.EmailChangeRepository;
import it.chalmers.gamma.signin.EmailChangeToken;


import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.deletion.DataDeletionRecorder;
import it.chalmers.gamma.deletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.deletion.JdbcDeletionClients;
import it.chalmers.gamma.images.Image;
import it.chalmers.gamma.images.ImageService;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.mail.MailPurpose.Flow;
import it.chalmers.gamma.people.AccountLookup;
import it.chalmers.gamma.people.AdminRepository;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.UserRepository;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.StaleDomainObjectException;
import it.chalmers.gamma.signin.PasswordResetRepository;
import it.chalmers.gamma.signin.PasswordResetToken;
import it.chalmers.gamma.signin.CredentialRepository;
import it.chalmers.gamma.signin.EmailChangedByAdmin;
import it.chalmers.gamma.signin.JdbcSessionCleanupQueue;
import it.chalmers.gamma.signin.RecoverySettings;
import it.chalmers.gamma.people.UnencryptedPassword;
import it.chalmers.gamma.testing.IdentityFixture;
import java.util.List;
import java.util.Optional;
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
                new ImageService() {
                  @Override
                  public ImageUri saveImage(Image image) {
                    return new ImageUri("alice.jpg");
                  }

                  @Override
                  public void removeImage(ImageUri imageUri) {}

                  @Override
                  public ImageDetails getImage(ImageUri imageUri) {
                    return null;
                  }
                }));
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
    var loaded = details();
    context
        .getBean(UserRepository.class)
        .setEmail(user, new Email("alice@example.org"), new Email("verified@example.org"));
    assertThrows(
        StaleDomainObjectException.class, () -> update("alice@example.org", Optional.of(loaded)));
    assertEquals("verified@example.org", email());
    assertTrue(events.isEmpty());
    update("verified@example.org", Optional.of(details()));
    assertEquals(
        "Target",
        db.queryForObject("SELECT nick FROM g_user WHERE user_id=?", String.class, user.value()));
    update("verified@example.org");
    assertEquals("verified@example.org", email());
  }

  @Test
  void anEditStaysCurrentWhileTheAccountChangesItsAvatarOrPassword() {
    var loaded = details();
    int version = version();
    context.getBean(UserRepository.class).setAvatar(user, new ImageUri("alice.jpg"));
    context
        .getBean(CredentialRepository.class)
        .setPassword(user, new UnencryptedPassword("password7331"));
    assertNotEquals(version, version());

    update("alice@example.org", Optional.of(loaded));

    assertEquals("Target", nick());
  }

  private UserAdministration.Details details() {
    return db.queryForObject(
        "SELECT nick,first_name,last_name,email,language,acceptance_year FROM g_user WHERE user_id=?",
        (row, index) ->
            new UserAdministration.Details(
                row.getString("nick"),
                row.getString("first_name"),
                row.getString("last_name"),
                row.getString("email"),
                row.getString("language"),
                row.getInt("acceptance_year")),
        user.value());
  }

  @Test
  void aProfileFormStaysCurrentThroughAnAvatarChangeButNotAnAdministratorsCorrection()
      throws Exception {
    var me = context.getBean(MeFacade.class);
    signIn(user);
    var opened = shown();
    int version = version();
    me.setAvatar(new Image() {});
    assertEquals(version, version());
    me.updateMe(
        new MeFacade.Profile("Mine", opened.firstName(), opened.lastName(), "EN"),
        Optional.of(opened));
    assertEquals("Mine", nick());
    assertEquals(
        "alice.jpg",
        db.queryForObject(
            "SELECT avatar_uri FROM g_user_avatar_uri WHERE user_id=?",
            String.class,
            user.value()));

    var reopened = shown();
    me.deleteAvatar();
    context
        .getBean(CredentialRepository.class)
        .setPassword(user, new UnencryptedPassword("password7331"));
    signIn(admin);
    update("alice@example.org");
    signIn(user);
    assertThrows(
        StaleDomainObjectException.class,
        () -> me.updateMe(new MeFacade.Profile("Again", "Al", "Ice", "EN"), Optional.of(reopened)));
    assertEquals("Target", nick());
    me.updateMe(new MeFacade.Profile("Again", "Tar", "Get", "EN"), Optional.of(shown()));
    assertEquals("Again", nick());
    me.updateMe(new MeFacade.Profile("Last", "Tar", "Get", "EN"), Optional.empty());
    assertEquals("Last", nick());
  }

  private MeFacade.Profile shown() {
    return db.queryForObject(
        "SELECT nick,first_name,last_name,language FROM g_user WHERE user_id=?",
        (row, index) ->
            new MeFacade.Profile(
                row.getString("nick"),
                row.getString("first_name"),
                row.getString("last_name"),
                row.getString("language")),
        user.value());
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
    update(email, Optional.empty());
  }

  private void update(String email, Optional<UserAdministration.Details> loaded) {
    facade.updateUser(
        new UserAdministration.UpdateUser(
            user.value(), "Target", "Tar", "Get", email, "EN", 2026, loaded));
  }

  private int version() {
    return db.queryForObject(
        "SELECT coalesce(version, 0) FROM g_user WHERE user_id=?", Integer.class, user.value());
  }
}
