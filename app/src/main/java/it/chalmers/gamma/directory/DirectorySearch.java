package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.groups.DirectoryQueries;
import it.chalmers.gamma.people.DirectoryVisibility;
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
