package it.chalmers.gamma.app.accountscaffold;

import it.chalmers.gamma.app.apikey.domain.ApiKeyId;
import it.chalmers.gamma.app.apikey.domain.ApiKeyScope;
import it.chalmers.gamma.app.authentication.AccessGuard;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class AccountScaffoldFacade {
  private final AccessGuard accessGuard;
  private final AccountScaffoldQueries accounts;

  public AccountScaffoldFacade(AccessGuard accessGuard, AccountScaffoldQueries accounts) {
    this.accessGuard = accessGuard;
    this.accounts = accounts;
  }

  public List<AccountScaffoldQueries.SuperGroup> getActiveSuperGroups() {
    return accounts.superGroups(scaffoldKey());
  }

  public List<AccountScaffoldQueries.User> getActiveUsers() {
    return accounts.managedUsers(scaffoldKey());
  }

  public List<AccountScaffoldQueries.ProvisionUser> getProvisionUsers() {
    return accounts.provisionUsers(scaffoldKey());
  }

  private ApiKeyId scaffoldKey() {
    return accessGuard.requireScope(ApiKeyScope.ACCOUNTS_PROVISION).keyId();
  }
}
