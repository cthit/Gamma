package it.chalmers.gamma.groups;

import static java.util.function.Function.identity;
import static java.util.stream.Collectors.toUnmodifiableMap;

import it.chalmers.gamma.platform.db.Db;
import java.util.Map;
import java.util.Set;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDirectoryReferences implements DirectoryReferences {
  private final Db db;

  JdbcDirectoryReferences(Db db) {
    this.db = db;
  }

  @Override
  public Map<SuperGroupId, SuperGroupSummary> superGroups(Set<SuperGroupId> ids) {
    if (ids.isEmpty()) return Map.of();
    return this.db
        .list(
            SuperGroupSummary.SELECT + " WHERE s.super_group_id = ANY (?)",
            SuperGroupSummary::read,
            ids)
        .stream()
        .collect(toUnmodifiableMap(group -> new SuperGroupId(group.id()), identity()));
  }

  @Override
  public Map<PostId, Post> posts(Set<PostId> ids) {
    if (ids.isEmpty()) return Map.of();
    return this.db
        .list(
            "SELECT "
                + Post.COLUMNS
                + " FROM g_post p JOIN g_text pt ON pt.text_id=p.post_name"
                + " WHERE p.post_id = ANY (?)",
            Post::read,
            ids)
        .stream()
        .collect(toUnmodifiableMap(post -> new PostId(post.id()), identity()));
  }
}
