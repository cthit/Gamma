package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.ApiKeyId;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.List;
import java.util.Set;
import org.springframework.stereotype.Service;

/**
 * The groups that one person is or was in, newest first.
 *
 * <p>This does not ask whether the caller may see the person. Find that out first.
 */
@Service
public class Memberships {
  private static final String SELECT =
      "SELECT "
          + GroupSummary.COLUMNS
          + ","
          + Post.COLUMNS
          + ",m.unofficial_post_name FROM "
          + GroupSummary.TABLES
          + """
          JOIN g_membership m ON m.group_id=g.group_id
          JOIN g_post p ON p.post_id=m.post_id
          JOIN g_text pt ON pt.text_id=p.post_name
          WHERE m.user_id=?
          """;

  private static final String ORDER =
      " ORDER BY " + GroupSummary.NEWEST_FIRST + ",p.post_order,p.post_id";

  private final Db db;

  Memberships(Db db) {
    this.db = db;
  }

  public List<Membership> of(UserId user) {
    return this.db.list(SELECT + ORDER, Memberships::read, user);
  }

  /** Only in super groups of the types that an administrator chose for this key. */
  public List<Membership> shownToInfoKey(ApiKeyId key, UserId user) {
    return this.db.list(
        SELECT
            + """
            AND s.super_group_type_name IN (
              SELECT super_group_type_name FROM g_key_group_type
              WHERE key_type='INFO' AND api_key_id=?)
            """
            + ORDER,
        Memberships::read,
        user,
        key);
  }

  private static Membership read(Row row) {
    return new Membership(GroupSummary.read(row), Post.read(row), row.text("unofficial_post_name"));
  }

  public Set<SuperGroupId> superGroupsOf(UserId user) {
    return Set.copyOf(
        this.db.list(
            """
            SELECT DISTINCT g.super_group_id
            FROM g_membership m JOIN g_group g USING(group_id)
            WHERE m.user_id=?
            """,
            row -> new SuperGroupId(row.uuid("super_group_id")),
            user));
  }
}
