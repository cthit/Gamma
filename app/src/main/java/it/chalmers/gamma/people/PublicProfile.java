package it.chalmers.gamma.people;

import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.platform.db.Row;
import java.util.UUID;

public record PublicProfile(
    String cid,
    String nick,
    String firstName,
    String lastName,
    UUID id,
    int acceptanceYear,
    String avatarVersion) {

  public static final String COLUMNS =
      "u.user_id,u.cid,u.nick,u.first_name,u.last_name,u.acceptance_year,u.avatar_uri AS user_avatar";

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
