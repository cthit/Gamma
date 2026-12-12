package it.chalmers.gamma.adapter.secondary.jdbc.directory;

import static it.chalmers.gamma.adapter.secondary.jdbc.directory.DirectoryRows.*;

import it.chalmers.gamma.app.directory.DirectoryReferences;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import java.util.Map;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcDirectoryReferences implements DirectoryReferences {
  private final JdbcTemplate db;

  public JdbcDirectoryReferences(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public Map<SuperGroupId, SuperGroupSummary> superGroups(Set<SuperGroupId> ids) {
    if (ids.isEmpty()) return Map.of();
    return db
        .query(
            "SELECT " + SUPER_GROUP + " FROM " + SUPER_FROM + " WHERE s.super_group_id = ANY (?)",
            DirectoryRows::superGroup,
            (Object) ids.stream().map(SuperGroupId::value).toArray(UUID[]::new))
        .stream()
        .collect(
            Collectors.toUnmodifiableMap(
                group -> new SuperGroupId(group.id()), Function.identity()));
  }

  @Override
  public Map<PostId, PostSummary> posts(Set<PostId> ids) {
    if (ids.isEmpty()) return Map.of();
    return db
        .query(
            """
            SELECT p.post_id,p.version AS post_version,p.email_prefix,p.post_order,
                   pt.sv AS post_sv,pt.en AS post_en
            FROM g_post p JOIN g_text pt ON pt.text_id=p.post_name
            WHERE p.post_id = ANY (?)
            """,
            (row, n) -> post(row, row.getString("email_prefix")),
            (Object) ids.stream().map(PostId::value).toArray(UUID[]::new))
        .stream()
        .collect(Collectors.toUnmodifiableMap(post -> new PostId(post.id()), Function.identity()));
  }
}
