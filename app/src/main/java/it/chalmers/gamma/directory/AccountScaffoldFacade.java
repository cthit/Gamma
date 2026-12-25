package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.ApiKeyType;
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

  private ApiKeyId scaffoldKey() {
    return accessGuard.requireApi(ApiKeyType.ACCOUNT_SCAFFOLD).keyId();
  }
}
