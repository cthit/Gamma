package it.chalmers.gamma.app.directory;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;

import it.chalmers.gamma.app.apikey.domain.ApiKeyType;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class InfoDirectory {
  private final AccessGuard access;
  private final InfoQueries queries;

  public InfoDirectory(AccessGuard access, InfoQueries queries) {
    this.access = access;
    this.queries = queries;
  }

  public List<InfoQueries.GroupType> groups() {
    if (access.actor() instanceof Actor.Api) {
      return queries.groups(
          new InfoQueries.Scope.InfoKey(access.requireApi(ApiKeyType.INFO).keyId()));
    }
    access.require(isAdmin());
    return queries.groups(new InfoQueries.Scope.Administrator());
  }
}
