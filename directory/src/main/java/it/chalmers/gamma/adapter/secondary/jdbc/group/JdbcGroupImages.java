package it.chalmers.gamma.adapter.secondary.jdbc.group;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.one;

import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.image.GroupImageQueries;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.List;
import java.util.Optional;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Isolation;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional(readOnly = true, isolation = Isolation.REPEATABLE_READ)
public class JdbcGroupImages implements GroupImageQueries {
  private final JdbcTemplate db;

  public JdbcGroupImages(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public Optional<Images> imagesOf(GroupId group) {
    return one(
        db,
        """
        SELECT i.avatar_uri, i.banner_uri
        FROM g_group g LEFT JOIN g_group_images_uri i USING (group_id)
        WHERE g.group_id=?
        """,
        JdbcGroupImages::images,
        group.value());
  }

  @Override
  public List<Images> uploadsOf(SuperGroupId superGroup) {
    return db.query(
        """
        SELECT i.avatar_uri, i.banner_uri
        FROM g_group g JOIN g_group_images_uri i USING (group_id)
        WHERE g.super_group_id=? AND (i.avatar_uri IS NOT NULL OR i.banner_uri IS NOT NULL)
        """,
        JdbcGroupImages::images,
        superGroup.value());
  }

  private static Images images(ResultSet row, int index) throws SQLException {
    return new Images(
        Optional.ofNullable(row.getString("avatar_uri")).map(ImageUri::new),
        Optional.ofNullable(row.getString("banner_uri")).map(ImageUri::new));
  }
}
