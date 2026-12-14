package it.chalmers.gamma.app.client;

import it.chalmers.gamma.app.client.ClientGrantPolicy.Issuance;
import it.chalmers.gamma.app.client.ClientGrantPolicy.Stage;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.AccountLock;
import it.chalmers.gamma.app.user.domain.UserId;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class ClientGrantIssuing {
  public interface Grant {
    boolean withdrawsAccess();

    boolean isSignedIn();

    boolean givesAccess();

    Stage stage();

    void withdraw();

    boolean store();
  }

  public static final class RefusedException extends RuntimeException {}

  public static final class MembershipRequiredException extends RuntimeException {}

  private final AccountLock accounts;
  private final ClientGrantPolicy policy;

  public ClientGrantIssuing(AccountLock accounts, ClientGrantPolicy policy) {
    this.accounts = accounts;
    this.policy = policy;
  }

  @Transactional
  public void record(UserId user, ClientUid client, Grant grant) {
    accounts.lockForUpdate(user);
    if (grant.withdrawsAccess()) {
      grant.withdraw();
      return;
    }
    if (!grant.isSignedIn()) throw new RefusedException();
    var decision = policy.issuance(user, client, grant.stage());
    if (decision == Issuance.MEMBERSHIP_REQUIRED && !grant.givesAccess())
      throw new MembershipRequiredException();
    if (decision != Issuance.GRANTED || !grant.store()) throw new RefusedException();
  }
}
