package it.chalmers.gamma.adapter.secondary.jdbc;

import it.chalmers.gamma.adapter.secondary.jdbc.outbox.NotificationOutbox;
import it.chalmers.gamma.adapter.secondary.jdbc.secret.MasterSecret;
import it.chalmers.gamma.adapter.secondary.jdbc.signin.*;
import it.chalmers.gamma.adapter.secondary.jdbc.user.*;
import it.chalmers.gamma.adapter.secondary.jdbc.user.admin.AdminRepositoryAdapter;
import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.mail.domain.MailPurpose.*;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.oauth2.AuthorizationRevocations;
import it.chalmers.gamma.app.signin.SignInChanged;
import it.chalmers.gamma.app.signin.domain.RecentSignIn;
import it.chalmers.gamma.app.user.AccountRevocations;
import it.chalmers.gamma.app.user.ProfilePolicy;
import it.chalmers.gamma.app.user.domain.*;
import java.util.*;
import org.junit.jupiter.api.BeforeEach;
import org.springframework.context.PayloadApplicationEvent;
import org.springframework.security.crypto.factory.PasswordEncoderFactories;
import org.springframework.security.crypto.password.PasswordEncoder;

public abstract class IdentityFixture extends PostgresTest {
  protected final TestActor actors = new TestActor();
  protected final UserId admin = UserId.generate();
  protected final List<Object> events = new ArrayList<>();
  protected final List<UserId> revokedGrants = new ArrayList<>();
  protected boolean recent;
  protected boolean current;
  protected boolean rejectNotification;

  @Override
  protected void configure() {
    context.registerBean(TestActor.class, () -> actors);
    context.registerBean(MasterSecret.class, () -> new MasterSecret(new byte[MasterSecret.BYTES]));
    context.registerBean(
        PasswordEncoder.class, PasswordEncoderFactories::createDelegatingPasswordEncoder);
    context.registerBean(
        ProfilePolicy.class, () -> new ProfilePolicy(actors, (users, client) -> Set.of()));
    context.registerBean(AccessGuard.class, () -> new AccessGuard(actors, null));
    context.registerBean(
        AuthorizationRevocations.class,
        () ->
            new AuthorizationRevocations() {
              @Override
              public void revokeApproval(UserId user, ClientUid client) {
                throw new AssertionError();
              }

              @Override
              public void revokeUser(UserId user) {
                revokedGrants.add(user);
              }
            });
    context.registerBean(
        RecentSignIn.class,
        () ->
            new RecentSignIn() {
              public boolean isRecent() {
                return recent && current;
              }

              public boolean isCurrent() {
                return current;
              }
            });
    context.addApplicationListener(event -> {
      if (event instanceof PayloadApplicationEvent<?> payload) {
        events.add(payload.getPayload());
        if (rejectNotification && payload.getPayload() instanceof SignInChanged)
          throw new IllegalStateException("Notification failure");
      }
    });
    context.register(
        QueuedMail.class,
        NotificationOutbox.class,
        AccountQueries.class,
        UserRepositoryAdapter.class,
        JdbcAccountSecurity.class,
        AdminRepositoryAdapter.class,
        UsableAdminGuard.class,
        UserEmailChangeRepositoryAdapter.class,
        UserPasswordResetRepositoryAdapter.class,
        JdbcSignInRequirements.class,
        JdbcPasskeys.class,
        TotpSecretCipher.class,
        UserRecoveryKeyRepositoryAdapter.class,
        UserTotpRepositoryAdapter.class,
        AccountRevocations.class);
  }

  @BeforeEach
  protected void prepareIdentity() {
    actors.signOut();
    revokedGrants.clear();
    recent = true;
    current = true;
    rejectNotification = false;
    events.clear();
    insertUser(admin, "admin", false);
    context.getBean(AdminRepository.class).setAdmin(admin, true);
  }

  protected void signIn(UserId id) {
    var profile =
        context
            .getBean(AccountQueries.class)
            .findById(id.value())
            .orElseThrow()
            .authenticatedProfile();
    actors.signIn(profile, context.getBean(AdminRepository.class).isAdmin(id));
  }

  protected void queue(Flow flow, UserId id) {
    context
        .getBean(MailService.class)
        .sendChallenge(
            new Challenge(flow, id.value().toString()),
            "test@example.org",
            "Verification",
            "fixture");
  }

  protected int queued() {
    return db.queryForObject(
        "SELECT count(*) FROM g_notification_outbox WHERE payload IS NOT NULL", Integer.class);
  }
}
