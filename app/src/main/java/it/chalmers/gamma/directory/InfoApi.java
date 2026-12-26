package it.chalmers.gamma.directory;

import it.chalmers.gamma.access.ApiKeyType;
import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.groups.GroupImages;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Row;
import java.util.ArrayList;
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.UUID;
import org.jspecify.annotations.Nullable;
import org.springframework.stereotype.Service;

/**
 * Everyone who is or was in a group, for a website that presents the division. It asks with an INFO
 * key, for which an administrator chose the types of super groups. Locked accounts are left out.
 *
 * <p>The records are the public JSON, with these names in this order.
 */
@Service
class InfoApi {

  record SuperGroupType(String type, List<SuperGroupWithMembers> superGroups) {}

  /** Has a banner or an avatar if one of its groups has. */
  record SuperGroupWithMembers(
      SuperGroup superGroup, boolean hasBanner, boolean hasAvatar, List<Member> members) {}

  record SuperGroup(
      UUID id,
      String name,
      String prettyName,
      String type,
      String svDescription,
      String enDescription) {}

  record Member(User user, Post post, @Nullable String unofficialPostName) {}

  record User(
      String cid, String nick, String firstName, String lastName, UUID id, int acceptanceYear) {
    static User of(PublicProfile profile) {
      return new User(
          profile.cid(),
          profile.nick(),
          profile.firstName(),
          profile.lastName(),
          profile.id(),
          profile.acceptanceYear());
    }
  }

  record Post(UUID id, String svName, String enName, @Nullable String emailPrefix) {}

  private static final String EVERYONE =
      """
      SELECT t.super_group_type_name,
             s.super_group_id,s.e_name,s.pretty_name,st.sv,st.en,
             bool_or(i.banner_uri IS NOT NULL) OVER one_super_group AS has_banner,
             bool_or(i.avatar_uri IS NOT NULL) OVER one_super_group AS has_avatar,
             %s,m.unofficial_post_name,
             p.post_id,pt.sv AS post_sv,pt.en AS post_en,p.email_prefix
      FROM g_super_group_type t
      LEFT JOIN (g_super_group s JOIN g_text st ON st.text_id=s.description)
        ON s.super_group_type_name=t.super_group_type_name
      LEFT JOIN g_group g ON g.super_group_id=s.super_group_id
      LEFT JOIN %s i ON i.group_id=g.group_id
      LEFT JOIN g_membership m ON m.group_id=g.group_id
      LEFT JOIN g_public_profile u ON u.user_id=m.user_id AND NOT u.locked
      LEFT JOIN g_post p ON p.post_id=m.post_id
      LEFT JOIN g_text pt ON pt.text_id=p.post_name
      WHERE t.super_group_type_name IN (
        SELECT super_group_type_name FROM g_key_group_type
        WHERE key_type='INFO' AND api_key_id=?)
      WINDOW one_super_group AS (PARTITION BY s.super_group_id)
      ORDER BY t.super_group_type_name,s.e_name,p.post_order,u.cid,g.group_id
      """
          .formatted(PublicProfile.COLUMNS, GroupImages.LATEST_PAIR_PER_GROUP);

  private final Db db;

  InfoApi(Db db) {
    this.db = db;
  }

  /** The types of the key, also those that no super group has. */
  List<SuperGroupType> everyone() {
    var lines = this.db.list(EVERYONE, Line::read, Caller.service(ApiKeyType.INFO).keyId());
    var types = new LinkedHashMap<String, Map<UUID, SuperGroupWithMembers>>();
    for (var line : lines) {
      var superGroups = types.computeIfAbsent(line.type(), type -> new LinkedHashMap<>());
      if (line.superGroup() == null) continue;
      var superGroup =
          superGroups.computeIfAbsent(line.superGroup().superGroup().id(), id -> line.superGroup());
      if (line.member() != null) superGroup.members().add(line.member());
    }
    return types.entrySet().stream()
        .map(type -> new SuperGroupType(type.getKey(), List.copyOf(type.getValue().values())))
        .toList();
  }

  /** One post of one person, if there is any. The super group has no members yet. */
  private record Line(
      String type, @Nullable SuperGroupWithMembers superGroup, @Nullable Member member) {

    static Line read(Row row) {
      String type = row.text("super_group_type_name");
      if (row.uuid("super_group_id") == null) return new Line(type, null, null);
      var superGroup =
          new SuperGroupWithMembers(
              new SuperGroup(
                  row.uuid("super_group_id"),
                  row.text("e_name"),
                  row.text("pretty_name"),
                  type,
                  row.text("sv"),
                  row.text("en")),
              row.is("has_banner"),
              row.is("has_avatar"),
              new ArrayList<>());
      if (row.uuid("user_id") == null) return new Line(type, superGroup, null);
      var post =
          new Post(
              row.uuid("post_id"),
              row.text("post_sv"),
              row.text("post_en"),
              row.text("email_prefix"));
      return new Line(
          type,
          superGroup,
          new Member(User.of(PublicProfile.read(row)), post, row.text("unofficial_post_name")));
    }
  }
}
