package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.groups.GroupSummary;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Who should have an account elsewhere, such as at Google, because of the groups they are in. A
 * service with an ACCOUNT_SCAFFOLD key asks, and creates the accounts.
 *
 * <p>An administrator chooses the types of super groups for each key, and which of the types have
 * managed accounts. Those are only for people trained in GDPR. Locked accounts are included, so
 * that nobody loses their mail because they can't sign in to Gamma.
 *
 * <p>The records are the public JSON, with these names in this order.
 */
@Service
public class AccountScaffoldApi {

  record SuperGroup(
      String name, String prettyName, String type, List<Group> groups, boolean useManagedAccount) {}

  record Group(String name, String prettyName, List<Member> members) {}

  record Member(Post post, User user) {}

  record Post(UUID postId, String svText, String enText, @Nullable String emailPrefix) {}

  record User(String email, String cid, String firstName, String lastName, String nick) {
    static User read(Row row) {
      return new User(
          row.text("email"),
          row.text("cid"),
          row.text("first_name"),
          row.text("last_name"),
          row.text("nick"));
    }
  }

  private final Db db;

  AccountScaffoldApi(Db db) {
    this.db = db;
  }

  /** Everyone who should have a managed account. */
  List<User> managedUsers() {
    return this.db.list(
        """
        SELECT DISTINCT u.email,u.cid,u.first_name,u.last_name,u.nick
        FROM g_key_group_type k
        JOIN g_directory_term g USING (super_group_type_name)
        JOIN g_directory_assignment m ON m.group_id=g.group_id
        JOIN g_gdpr_trained trained ON trained.user_id=m.user_id
        JOIN g_user u ON u.user_id=m.user_id
        WHERE k.api_key_id=? AND k.key_type='ACCOUNT_SCAFFOLD' AND k.managed
        ORDER BY u.cid
        """,
        User::read,
        Caller.service(ApiKeyType.ACCOUNT_SCAFFOLD).keyId());
  }

  /** Those that have groups, with everyone in them. */
  List<SuperGroup> superGroups() {
    var lines =
        this.db.list(
            """
            SELECT g.parent,g.parent_pretty,g.super_group_type_name,k.managed,
                   g.e_name,g.pretty_name,g.year_start,g.year_end,
                   m.post_id,m.sv,m.en,m.email_prefix,
                   u.email,u.cid,u.first_name,u.last_name,u.nick
            FROM g_key_group_type k
            JOIN g_directory_term g USING (super_group_type_name)
            LEFT JOIN g_directory_assignment m ON m.group_id=g.group_id AND
              (NOT k.managed OR EXISTS (SELECT 1 FROM g_gdpr_trained WHERE user_id=m.user_id))
            LEFT JOIN g_user u ON u.user_id=m.user_id
            WHERE k.api_key_id=? AND k.key_type='ACCOUNT_SCAFFOLD'
            ORDER BY g.parent,g.e_name,m.post_order,u.cid
            """,
            Line::read,
            Caller.service(ApiKeyType.ACCOUNT_SCAFFOLD).keyId());
    // The names of super groups are unique, and so are those of groups.
    var superGroups = new LinkedHashMap<String, SuperGroup>();
    var groups = new HashMap<String, Group>();
    for (var line : lines) {
      superGroups.putIfAbsent(line.superGroup().name(), line.superGroup());
      var group = groups.get(line.group().name());
      if (group == null) {
        group = line.group();
        groups.put(group.name(), group);
        superGroups.get(line.superGroup().name()).groups().add(group);
      }
      if (line.member() != null) group.members().add(line.member());
    }
    return List.copyOf(superGroups.values());
  }

  /** One post of one person, if there is any. The super group and the group are still empty. */
  private record Line(SuperGroup superGroup, Group group, @Nullable Member member) {
    static Line read(Row row) {
      var superGroup =
          new SuperGroup(
              row.text("parent"),
              row.text("parent_pretty"),
              row.text("super_group_type_name"),
              new ArrayList<>(),
              row.is("managed"));
      var group =
          new Group(
              row.text("e_name"),
              GroupSummary.displayName(
                  row.text("pretty_name"),
                  row.numberOrNull("year_start"),
                  row.numberOrNull("year_end")),
              new ArrayList<>());
      if (row.uuid("post_id") == null) return new Line(superGroup, group, null);
      var post =
          new Post(row.uuid("post_id"), row.text("sv"), row.text("en"), row.text("email_prefix"));
      return new Line(superGroup, group, new Member(post, User.read(row)));
    }
  }
}
