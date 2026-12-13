package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.domain.UserAvatars;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class JdbcUserAvatars implements UserAvatars {
  private final JdbcTemplate db;

  public JdbcUserAvatars(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public Optional<ImageUri> getAvatarUri(UserId id) {
    return one(
        db,
        "SELECT avatar_uri FROM g_user_avatar_uri WHERE user_id=?",
        (r, n) -> new ImageUri(r.getString(1)),
        id.value());
  }
}
