package it.chalmers.gamma.adapter.secondary.jdbc.user;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.user.domain.UserAvatarRepository;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.Optional;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class UserAvatarRepositoryAdapter implements UserAvatarRepository {
  private final JdbcTemplate db;

  public UserAvatarRepositoryAdapter(JdbcTemplate db) {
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

  @Override
  public void removeAvatarUri(UUID id) {
    db.update("DELETE FROM g_user_avatar_uri WHERE user_id=?", id);
  }
}
