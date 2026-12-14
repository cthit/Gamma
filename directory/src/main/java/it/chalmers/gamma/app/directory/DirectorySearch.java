package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import java.util.UUID;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class DirectorySearch {
  private final AccessGuard access;
  private final DirectoryQueries queries;

  public DirectorySearch(AccessGuard access, DirectoryQueries queries) {
    this.access = access;
    this.queries = queries;
  }

  public record Result(UUID me, boolean admin, DirectoryQueries.SearchIndex index) {}

  @Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
  public Result load() {
    var caller = access.requireUser();
    return new Result(
        caller.userId().value(),
        caller.isAdmin(),
        queries.search(DirectoryVisibility.forUser(caller)));
  }
}
