package it.chalmers.gamma.adapter.secondary.jdbc.user;

import it.chalmers.gamma.app.user.GrantedProfiles;
import it.chalmers.gamma.app.user.ProfilePolicy;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
public class JdbcGrantedProfiles implements GrantedProfiles {
  private final AccountQueries accounts;
  private final ProfilePolicy policy;

  public JdbcGrantedProfiles(AccountQueries accounts, ProfilePolicy policy) {
    this.accounts = accounts;
    this.policy = policy;
  }

  @Override
  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Optional<GammaUser> forGrant(ProfilePolicy.OAuthGrant grant) {
    return accounts
        .findById(grant.subject().value())
        .flatMap(account ->
            account.visibleTo(policy.access(grant, new UserId(account.id()), account.locked())));
  }
}
