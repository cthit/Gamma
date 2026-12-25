package it.chalmers.gamma.oauth;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.AccountQueries;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.ProfilePolicy;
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
