package it.chalmers.gamma.groups;

import java.util.Map;
import java.util.Set;

public interface DirectoryReferences {
  Map<SuperGroupId, SuperGroupSummary> superGroups(Set<SuperGroupId> ids);

  Map<PostId, PostSummary> posts(Set<PostId> ids);
}
