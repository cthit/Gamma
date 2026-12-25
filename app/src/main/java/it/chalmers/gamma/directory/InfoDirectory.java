package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.ApiKeyType;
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
    return queries.groups(access.requireApi(ApiKeyType.INFO).keyId());
  }
}
