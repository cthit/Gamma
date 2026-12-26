package it.chalmers.gamma.groups;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Row;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

public record Post(
    UUID id, int version, String svName, String enName, @Nullable String emailPrefix, int order) {

  static final String COLUMNS =
      """
      p.post_id,p.version AS post_version,p.email_prefix,p.post_order,
      pt.sv AS post_sv,pt.en AS post_en
      """;

  static Post read(Row row) {
    return new Post(
        row.uuid("post_id"),
        row.number("post_version"),
        row.text("post_sv"),
        row.text("post_en"),
        row.text("email_prefix"),
        row.number("post_order"));
  }

  static PostId id(String text) {
    return new PostId(Id.parse(text, Post::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("The post was not found.");
  }
}
