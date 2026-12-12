package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.user.AdminProfile;
import it.chalmers.gamma.app.user.ProfileQueries;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcProfileQueries implements ProfileQueries {
  private final JdbcTemplate db;
  private final ProfileVisibility visibility;

  public JdbcProfileQueries(JdbcTemplate db, ProfileVisibility visibility) {
    this.db = db;
    this.visibility = visibility;
  }

  @Override
  public Optional<PublicProfile> publicProfile(UserId id) {
    return one(
        db,
        "SELECT "
            + PublicProfileRows.PERSON
            + """
            ,u.locked FROM g_user u LEFT JOIN g_user_avatar_uri a USING(user_id)
            WHERE u.user_id=?
            """,
        (row, n) ->
            visibility.haveAccessToUser(id, row.getBoolean("locked"))
                ? PublicProfileRows.profile(row, n)
                : null,
        id.value());
  }

  @Override
  public Optional<AdminProfile> administrativeProfile(UserId id) {
    if (!visibility.accessToExtended(id)) return Optional.empty();
    return one(
        db,
        """
        SELECT user_id,cid,nick,first_name,last_name,version,acceptance_year,email,locked,language
        FROM g_user WHERE user_id=?
        """,
        (r, n) ->
            visibility.haveAccessToUser(id, r.getBoolean("locked"))
                ? new AdminProfile(
                    r.getString("cid"),
                    r.getString("nick"),
                    r.getString("first_name"),
                    r.getString("last_name"),
                    uuid(r, "user_id"),
                    r.getInt("version"),
                    r.getInt("acceptance_year"),
                    r.getString("email"),
                    r.getBoolean("locked"),
                    r.getString("language"))
                : null,
        id.value());
  }
}
