package it.chalmers.gamma.directory;

import it.chalmers.gamma.platform.rest.PublicApi;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

/** {@link AccountScaffoldApi} over HTTP. */
@PublicApi
@RequestMapping("/api/account-scaffold/v1")
public class AccountScaffoldApiController {

  private final AccountScaffoldApi accounts;

  AccountScaffoldApiController(AccountScaffoldApi accounts) {
    this.accounts = accounts;
  }

  @GetMapping("/supergroups")
  List<AccountScaffoldApi.SuperGroup> superGroups() {
    return this.accounts.superGroups();
  }

  @GetMapping("/users")
  List<AccountScaffoldApi.User> users() {
    return this.accounts.managedUsers();
  }
}
