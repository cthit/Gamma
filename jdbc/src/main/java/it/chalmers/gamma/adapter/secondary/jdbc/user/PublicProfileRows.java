package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.uuid;

import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.PublicProfile;
import java.sql.ResultSet;
import java.sql.SQLException;

public final class PublicProfileRows {
  private PublicProfileRows() {}

  public static final String PERSON =
      """
      u.user_id,u.cid,u.nick,u.first_name,u.last_name,u.acceptance_year,u.avatar_uri AS user_avatar
      """;

  public static String visible(String account) {
    return "(NOT " + account + ".locked OR ?)";
  }

  public static PublicProfile profile(ResultSet r, int row) throws SQLException {
    String avatar = r.getString("user_avatar");
    return new PublicProfile(
        r.getString("cid"),
        r.getString("nick"),
        r.getString("first_name"),
        r.getString("last_name"),
        uuid(r, "user_id"),
        r.getInt("acceptance_year"),
        ImageUri.userAvatarVersion(avatar == null ? null : new ImageUri(avatar)));
  }
}
