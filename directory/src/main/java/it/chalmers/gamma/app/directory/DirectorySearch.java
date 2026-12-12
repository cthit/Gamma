package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.authentication.AccessGuard;
import java.util.UUID;
import org.springframework.stereotype.Service;

@Service
public class DirectorySearch {
  private final AccessGuard access;
  private final DirectoryQueries queries;

  public DirectorySearch(AccessGuard access, DirectoryQueries queries) {
    this.access = access;
    this.queries = queries;
  }

  public record Result(UUID me, boolean admin, DirectoryQueries.SearchIndex index) {}

  public Result load() {
    var caller = access.requireUser();
    return new Result(
        caller.gammaUser().id().value(), caller.isAdmin(), queries.search(caller.isAdmin()));
  }
}
