package it.chalmers.gamma.adapter.secondary.jdbc.client.approvals;

import it.chalmers.gamma.adapter.secondary.jdbc.user.PublicProfileRows;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.consent.ApprovedPeople;
import it.chalmers.gamma.app.user.ProfileVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.Objects;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;

@Repository
public class JdbcApprovedPeople implements ApprovedPeople {
  private final JdbcTemplate db;
  private final ProfileVisibility visibility;

  public JdbcApprovedPeople(JdbcTemplate db, ProfileVisibility visibility) {
    this.db = db;
    this.visibility = visibility;
  }

  @Override
  public List<PublicProfile> forClient(ClientUid id) {
    return db
        .query(
            "SELECT "
                + PublicProfileRows.PERSON
                + """
                ,u.locked FROM g_user u LEFT JOIN g_user_avatar_uri a USING(user_id)
                JOIN g_user_approval ua ON ua.user_id=u.user_id WHERE ua.client_uid=?
                """,
            (r, n) -> {
              var profile = PublicProfileRows.profile(r, n);
              return visibility.haveAccessToUser(new UserId(profile.id()), r.getBoolean("locked"))
                  ? profile
                  : null;
            },
            id.value())
        .stream()
        .filter(Objects::nonNull)
        .toList();
  }
}
