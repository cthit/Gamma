package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import java.util.Map;
import java.util.Set;

public interface DirectoryReferences {
  Map<SuperGroupId, SuperGroupSummary> superGroups(Set<SuperGroupId> ids);

  Map<PostId, PostSummary> posts(Set<PostId> ids);
}
