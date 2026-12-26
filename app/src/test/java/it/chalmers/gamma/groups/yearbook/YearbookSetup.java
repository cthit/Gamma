package it.chalmers.gamma.groups.yearbook;

import it.chalmers.gamma.testing.GammaTest;
import it.chalmers.gamma.testing.Person;
import java.nio.charset.StandardCharsets;
import java.security.MessageDigest;
import java.security.NoSuchAlgorithmException;
import java.util.HexFormat;
import java.util.List;
import java.util.Locale;
import java.util.UUID;
import java.util.regex.Pattern;

/** What the directory shows, besides what {@link #given} can already set up. */
abstract class YearbookSetup extends GammaTest {

  static final String NO_AVATAR = version("default_user_avatar.jpg");
  static final String NO_GROUP_AVATAR = version("default_group_avatar.jpg");
  static final String NO_GROUP_BANNER = version("default_group_banner.jpg");

  final Person member(String cid, String nick, String firstName, String lastName) {
    var person = given.member(cid);
    db.update(
        "UPDATE g_user SET nick=?,first_name=?,last_name=? WHERE user_id=?",
        nick,
        firstName,
        lastName,
        person.uuid());
    return person;
  }

  final void avatar(Person person, String file) {
    db.update(
        "INSERT INTO g_user_avatar_uri(user_id,avatar_uri,version,created_at,updated_at) VALUES(?,?,1,now(),now())",
        person.uuid(),
        file);
  }

  final void images(UUID group, String avatar, String banner) {
    db.update(
        "INSERT INTO g_group_images_uri(group_id,avatar_uri,banner_uri,version,created_at,updated_at) VALUES(?,?,?,1,now(),now())",
        group,
        avatar,
        banner);
  }

  final void gdprTrained(Person person) {
    db.update("INSERT INTO g_gdpr_trained(user_id,created_at) VALUES(?,now())", person.uuid());
  }

  final void emailPrefix(UUID post, String prefix) {
    db.update("UPDATE g_post SET email_prefix=? WHERE post_id=?", prefix, post);
  }

  /** Given makes one name of two, but only the name shown to people may have capitals. */
  final UUID superGroup(String prettyName, String type) {
    var id = given.superGroup(shortName(prettyName), type);
    db.update("UPDATE g_super_group SET pretty_name=? WHERE super_group_id=?", prettyName, id);
    return id;
  }

  final UUID group(String prettyName, UUID superGroup) {
    return group(prettyName, superGroup, null, null);
  }

  final UUID group(String prettyName, UUID superGroup, Integer yearStart, Integer yearEnd) {
    var id = given.group(shortName(prettyName), superGroup, yearStart, yearEnd);
    prettyName(id, prettyName);
    return id;
  }

  private static String shortName(String prettyName) {
    return prettyName.toLowerCase(Locale.ROOT).replace(' ', '-');
  }

  final void prettyName(UUID group, String name) {
    db.update("UPDATE g_group SET pretty_name=? WHERE group_id=?", name, group);
  }

  final void createdAt(UUID group, String utc) {
    db.update("UPDATE g_group SET created_at=?::timestamp WHERE group_id=?", utc, group);
  }

  /** An alumni super group whose groups are the older years of another super group. */
  final UUID alumniOf(UUID current, String name) {
    var alumni = superGroup(name, "alumni");
    db.update("UPDATE g_super_group SET alumni_of=? WHERE super_group_id=?", current, alumni);
    return alumni;
  }

  /** The {@code ?v=} of an image, which browsers keep for a year. */
  static String version(String file) {
    try {
      byte[] hash =
          MessageDigest.getInstance("SHA-256").digest(file.getBytes(StandardCharsets.UTF_8));
      return HexFormat.of().formatHex(hash, 0, 8);
    } catch (NoSuchAlgorithmException impossible) {
      throw new IllegalStateException(impossible);
    }
  }

  /** One line of JSON, written on several. */
  static String json(String lines, Object... ids) {
    return lines.replaceAll("\\n\\s*", "").formatted(ids);
  }

  /** The values of a property wherever it is in a JSON answer, in the order of the answer. */
  static List<String> values(String json, String property) {
    return Pattern.compile("\"" + property + "\":\"?([^\",}]*)")
        .matcher(json)
        .results()
        .map(match -> match.group(1))
        .toList();
  }
}
