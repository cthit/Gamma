package it.chalmers.gamma.people;

import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.db.Row;
import java.util.UUID;

/** What members see of each other. The names of the parts are also the names in the public API. */
public record PublicProfile(
    String cid,
    String nick,
    String firstName,
    String lastName,
    UUID id,
    int acceptanceYear,
    String avatarVersion) {

  /** To select from {@code g_public_profile u}, for {@link #read}. */
  public static final String COLUMNS =
      "u.user_id,u.cid,u.nick,u.first_name,u.last_name,u.acceptance_year,u.avatar_uri AS user_avatar";

  /**
   * Which rows of {@code g_public_profile u} someone may see. The argument is whether they are an
   * administrator, since nobody else sees locked accounts. Every query that lists people has this.
   */
  public static final String VISIBLE = "(NOT u.locked OR ?)";

  public static PublicProfile read(Row row) {
    return new PublicProfile(
        row.text("cid"),
        row.text("nick"),
        row.text("first_name"),
        row.text("last_name"),
        row.uuid("user_id"),
        row.number("acceptance_year"),
        ImageUri.userAvatarVersion(ImageUri.orNull(row.text("user_avatar"))));
  }

  public String fullName() {
    return firstName + " '" + nick + "' " + lastName;
  }
}
