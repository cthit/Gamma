package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.user.AdminProfile;
import it.chalmers.gamma.app.user.ProfileQueries;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import java.util.stream.Collectors;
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
  public Map<UserId, PublicProfile> publicProfiles(Set<UserId> ids) {
    if (ids.isEmpty()) return Map.of();
    var access = visibility.forUsers(ids);
    return db
        .query(
            "SELECT "
                + PublicProfileRows.PERSON
                + """
                ,u.locked FROM g_public_profile u
                WHERE u.user_id = ANY (?)
                """,
            (row, n) ->
                access.visible(new UserId(uuid(row, "user_id")), row.getBoolean("locked"))
                    ? PublicProfileRows.profile(row, n)
                    : null,
            (Object) ids.stream().map(UserId::value).toArray(UUID[]::new))
        .stream()
        .filter(Objects::nonNull)
        .collect(
            Collectors.toUnmodifiableMap(profile -> new UserId(profile.id()), Function.identity()));
  }

  @Override
  public Optional<AdminProfile> administrativeProfile(UserId id) {
    if (visibility.access(id, false) != ProfileVisibility.Access.EXTENDED) return Optional.empty();
    return one(
        db,
        """
        SELECT user_id,cid,nick,first_name,last_name,version,acceptance_year,email,locked,language
        FROM g_user WHERE user_id=?
        """,
        (r, n) ->
            !r.getBoolean("locked")
                    || visibility.access(id, true) == ProfileVisibility.Access.EXTENDED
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
