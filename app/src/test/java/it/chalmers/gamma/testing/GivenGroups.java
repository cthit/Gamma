package it.chalmers.gamma.testing;

import java.util.Locale;
import java.util.UUID;
import org.springframework.jdbc.core.JdbcTemplate;

interface GivenGroups {

  JdbcTemplate db();

  UUID text(String sv, String en);

  default void superGroupType(String name) {
    db().update(
            "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now()) ON CONFLICT DO NOTHING",
            name);
  }

  default UUID committee(String name) {
    return superGroup(name, "committee");
  }

  default UUID board(String name) {
    return superGroup(name, "board");
  }

  default UUID superGroup(String name, String type) {
    return superGroup(UUID.randomUUID(), name, type);
  }

  default UUID superGroup(UUID id, String name, String type) {
    superGroupType(type);
    db().update(
            """
            INSERT INTO g_super_group(super_group_id,e_name,pretty_name,super_group_type_name,description,version,created_at,updated_at)
            VALUES(?,?,?,?,?,1,now(),now())
            """,
            id,
            shortName(name),
            name,
            type,
            text("Beskrivning av " + shortName(name), "Description of " + shortName(name)));
    return id;
  }

  default UUID alumniOf(UUID current, String name) {
    var alumni = superGroup(name, "alumni");
    db().update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", current, alumni);
    return alumni;
  }

  default UUID group(String name, UUID superGroup) {
    return group(name, superGroup, null, null);
  }

  default UUID group(String name, UUID superGroup, Integer yearStart, Integer yearEnd) {
    return group(shortName(name), name, superGroup, yearStart, yearEnd);
  }

  default UUID group(
      String shortName, String name, UUID superGroup, Integer yearStart, Integer yearEnd) {
    var id = UUID.randomUUID();
    db().update(
            """
            INSERT INTO g_group(group_id,e_name,pretty_name,super_group_id,year_start,year_end,version,created_at,updated_at)
            VALUES(?,?,?,?,?,?,1,clock_timestamp(),clock_timestamp())
            """,
            id,
            shortName,
            name,
            superGroup,
            yearStart,
            yearEnd);
    return id;
  }

  private static String shortName(String name) {
    return name.toLowerCase(Locale.ROOT).replace(' ', '-');
  }

  default void images(UUID group, String avatar, String banner) {
    db().update(
            "INSERT INTO g_group_images_uri(group_id,avatar_uri,banner_uri,version,created_at,updated_at) VALUES(?,?,?,1,now(),now())",
            group,
            avatar,
            banner);
  }

  default UUID post(String name) {
    return post(name, "");
  }

  default UUID post(String name, String emailPrefix) {
    long nextSortKey = db().queryForObject("SELECT count(*) FROM g_post", Long.class) + 1;
    var id = new UUID(nextSortKey, UUID.randomUUID().getLeastSignificantBits());
    db().update(
            """
            INSERT INTO g_post(post_id,post_name,email_prefix,post_order,version,created_at,updated_at)
            VALUES(?,?,?,(SELECT count(*) FROM g_post),1,now(),now())
            """,
            id,
            text(name + " (sv)", name),
            emailPrefix);
    return id;
  }

  default void membership(Person person, UUID group, UUID post) {
    membership(person, group, post, null);
  }

  default void membership(Person person, UUID group, UUID post, String ownPostName) {
    db().update(
            "INSERT INTO g_membership(user_id,group_id,post_id,unofficial_post_name,created_at) VALUES(?,?,?,?,now())",
            person.uuid(),
            group,
            post,
            ownPostName);
  }
}
