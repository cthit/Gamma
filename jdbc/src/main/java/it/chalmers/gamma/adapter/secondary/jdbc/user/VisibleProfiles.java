package it.chalmers.gamma.adapter.secondary.jdbc.user;

import it.chalmers.gamma.app.user.domain.GammaUser;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;

public interface VisibleProfiles {
  String COLUMNS =
      """
      u.user_id,u.cid,u.nick,u.first_name,u.last_name,u.email,u.acceptance_year,u.language,
      u.locked,u.version as user_version,a.avatar_uri as user_avatar,u.sessions_revoked_at,u.email_recovery,u.email_recovery_requires_verification
      """;
  String FROM = " g_user u LEFT JOIN g_user_avatar_uri a ON a.user_id=u.user_id ";

  Optional<GammaUser> visible(ResultSet row) throws SQLException;

  List<GammaUser> profiles(String suffix, Object... params);
}
