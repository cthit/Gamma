package it.chalmers.gamma.directory;

import it.chalmers.gamma.platform.rest.PublicApi;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;

@PublicApi
@RequestMapping(AccountScaffoldV1ApiController.URI)
public class AccountScaffoldV1ApiController {

  public static final String URI = "/api/account-scaffold/v1";

  private final AccountScaffoldFacade accountScaffoldFacade;

  public AccountScaffoldV1ApiController(AccountScaffoldFacade accountScaffoldFacade) {
    this.accountScaffoldFacade = accountScaffoldFacade;
  }

  @GetMapping("/supergroups")
  public List<AccountScaffoldQueries.SuperGroup> getSuperGroups() {
    return this.accountScaffoldFacade.getActiveSuperGroups();
  }

  @GetMapping("/users")
  public List<AccountScaffoldQueries.User> getUsers() {
    return this.accountScaffoldFacade.getActiveUsers();
  }
}
