package it.chalmers.gamma.people;

import static it.chalmers.gamma.platform.db.JdbcRows.*;

import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.images.ImageUri;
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
