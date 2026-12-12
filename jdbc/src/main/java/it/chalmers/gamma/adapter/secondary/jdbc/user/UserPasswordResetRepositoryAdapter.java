package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.admin.domain.AdminRepository;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordReset;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetRepository;
import it.chalmers.gamma.app.user.passwordreset.domain.PasswordResetToken;
import java.time.Instant;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserPasswordResetRepositoryAdapter implements PasswordResetRepository {
  private final JdbcTemplate db;
  private final AccountQueries accounts;
  private final AdminRepository admins;
  private final UserRepository users;

  public UserPasswordResetRepositoryAdapter(
      JdbcTemplate db, AccountQueries accounts, AdminRepository admins, UserRepository users) {
    this.db = db;
    this.accounts = accounts;
    this.admins = admins;
    this.users = users;
  }

  private static final String VALID =
      """
      created_at > ? AND EXISTS (SELECT 1 FROM g_user u WHERE u.user_id=g_password_reset.user_id
      AND (u.sessions_revoked_at IS NULL OR g_password_reset.created_at>u.sessions_revoked_at))
      """;

  private IssuedToken issue(UserId id, boolean admin, Optional<Email> expected)
      throws UserNotFoundException {
    try {
      users.lockSignInMethods(id);
    } catch (UserRepository.UserNotFoundException e) {
      throw new UserNotFoundException();
    }
    var user = accounts.findById(id.value()).orElseThrow(UserNotFoundException::new);
    if (user.locked()
        || expected.filter(email -> !email.value().equalsIgnoreCase(user.email())).isPresent()
        || admins.isAdmin(id)
        || (!admin && (!user.recovery() || user.verification()))) throw new UserNotFoundException();
    var token = PasswordResetToken.generate();
    var issued = PasswordReset.issue(id, Instant.now(), user.revokedAt());
    db.update(
        """
        INSERT INTO g_password_reset(user_id,token,admin_recovery,created_at) VALUES(?,?,?,?)
        ON CONFLICT(user_id) DO UPDATE SET token=excluded.token,admin_recovery=excluded.admin_recovery,created_at=excluded.created_at
        """,
        id.value(),
        token.hashed(),
        admin,
        timestamp(issued.createdAt()));
    return new IssuedToken(token, new Email(user.email()));
  }

  @Override
  public IssuedToken createNewToken(Email email) throws UserNotFoundException {
    return issue(
        users.findId(email).orElseThrow(UserNotFoundException::new), false, Optional.of(email));
  }

  @Override
  public IssuedToken createNewToken(Cid cid) throws UserNotFoundException {
    return issue(
        new UserId(accounts.findByCid(cid.value()).orElseThrow(UserNotFoundException::new).id()),
        false,
        Optional.empty());
  }

  @Override
  public IssuedToken createNewToken(UserId id) throws UserNotFoundException {
    return issue(id, false, Optional.empty());
  }

  @Override
  public IssuedToken createAdminRecoveryToken(UserId id) throws UserNotFoundException {
    return issue(id, true, Optional.empty());
  }

  private static Instant cutoff() {
    return Instant.now().minus(PasswordReset.LIFETIME);
  }

  private Optional<UserId> owner(PasswordResetToken token, boolean admin, boolean consume) {
    String where = " FROM g_password_reset WHERE token=? AND admin_recovery=? AND " + VALID;
    return one(
        db,
        consume ? "DELETE" + where + " RETURNING user_id" : "SELECT user_id" + where,
        (r, n) -> new UserId(uuid(r, "user_id")),
        token.hashed(),
        admin,
        timestamp(cutoff()));
  }

  @Override
  public Optional<UserId> getUserOfValidAdminRecoveryToken(PasswordResetToken token) {
    return owner(token, true, false);
  }

  @Override
  public Optional<UserId> getUserOfValidToken(PasswordResetToken token) {
    return owner(token, false, false);
  }

  @Override
  public UserId useAdminRecoveryToken(PasswordResetToken token) {
    return owner(token, true, true).orElseThrow(TokenNotFoundRuntimeException::new);
  }

  @Override
  public UserId useToken(PasswordResetToken token) {
    return owner(token, false, true).orElseThrow(TokenNotFoundRuntimeException::new);
  }

  @Override
  public int removeInvalidPasswordResetTokens() {
    return db.update("DELETE FROM g_password_reset WHERE NOT (" + VALID + ")", timestamp(cutoff()));
  }
}
