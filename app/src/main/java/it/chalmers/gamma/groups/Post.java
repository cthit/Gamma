package it.chalmers.gamma.groups;

import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.db.Row;
import java.util.UUID;
import org.jspecify.annotations.Nullable;

/**
 * What someone does in a group, such as chairperson. Every group chooses from the same posts.
 *
 * <p>The names of the parts are also the names in the public API. The email prefix is null where it
 * is not shown.
 */
public record Post(
    UUID id, int version, String svName, String enName, @Nullable String emailPrefix, int order) {

  /** To select from {@code g_post p JOIN g_text pt ON pt.text_id=p.post_name}. */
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

  /** The id in a request. */
  static PostId id(String text) {
    return new PostId(Id.parse(text, Post::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("The post was not found.");
  }
}
