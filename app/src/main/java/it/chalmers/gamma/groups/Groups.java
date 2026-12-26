package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atMost;
import static it.chalmers.gamma.platform.Rule.matches;
import static it.chalmers.gamma.platform.db.Db.violates;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.db.Db;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

/**
 * Changes groups. A group is a super group during one term, such as digIT 25, and the people who
 * had a post in it.
 *
 * <p>Every change raises the version of the group, also a new image or a new name of a post. A form
 * sends the version it was loaded with, so that it can't undo a change its user has not seen. The
 * oldest groups have no version, which counts as 0.
 */
@Service
public class Groups {
  /** The name of a group or a super group in links and in the mail system. */
  static final Rule NAME =
      all(
          NOT_EMPTY,
          matches(
              "^([0-9a-z\\-]{3,30})$",
              "Must be lowercase letters a - z, '-' and be of length between 3 - 30"));

  /** What someone calls their post in a group. It may be empty. */
  static final Rule UNOFFICIAL_POST_NAME = all(NO_HTML, atMost(50));

  /** The form saves the details and the members, which counts as two changes. */
  private static final int DETAILS_AND_ROSTER_VERSION_INCREMENT = 2;

  /** What an administrator decides about a group. */
  public record Details(
      String name,
      String prettyName,
      Optional<GroupYears> years,
      SuperGroupId superGroup,
      List<Member> members) {}

  /** A person and a post they have. The unofficial name is empty if they use the official one. */
  public record Member(UserId user, PostId post, String unofficialPostName) {}

  private final Db db;

  Groups(Db db) {
    this.db = db;
  }

  /** The id in a request. */
  static GroupId id(String text) {
    return new GroupId(Id.parse(text, Groups::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("Group not found");
  }

  /** The id in a request, of a group that exists. */
  GroupId requireExistingId(String text) {
    var id = id(text);
    if (!exists(id)) throw notFound();
    return id;
  }

  private boolean exists(GroupId id) {
    return this.db.exists("SELECT 1 FROM g_group WHERE group_id=?", id);
  }

  /** Every group there is or was, newest first. {@link Yearbook} knows who is in them. */
  public List<GroupSummary> list() {
    return this.db.list(
        GroupSummary.SELECT + " ORDER BY " + GroupSummary.NEWEST_FIRST, GroupSummary::read);
  }

  public boolean areThereAny() {
    return this.db.exists("SELECT 1 FROM g_group");
  }

  @Transactional
  public void create(GroupId id, Details group) {
    save(id, 0, group, DETAILS_AND_ROSTER_VERSION_INCREMENT);
  }

  /** Adds one of the groups that Gamma starts with when it runs on a developer's computer. */
  @Transactional
  public void addMock(GroupId id, Details group) {
    save(id, 0, group, 1);
  }

  /** {@code version} is that of the group when the form was loaded. */
  @Transactional
  public void change(GroupId id, int version, Details group) {
    if (this.db.exists("SELECT 1 FROM g_group WHERE e_name=? AND group_id<>?", group.name(), id)) {
      throw nameTaken();
    }
    if (!exists(id)) throw notFound();
    save(id, version, group, DETAILS_AND_ROSTER_VERSION_INCREMENT);
  }

  /** {@code version} is what the caller believes is stored, and 0 for one that is new. */
  private void save(GroupId id, int expectedVersion, Details group, int versionIncrement) {
    var stored = lockVersion(id);
    if (stored.orElse(0) != expectedVersion) throw Refusal.changed();
    var firstYear = group.years().map(GroupYears::start);
    var secondYear = group.years().map(GroupYears::end);
    try {
      if (stored.isEmpty()) {
        this.db.update(
            """
            INSERT INTO g_group(group_id,e_name,pretty_name,year_start,year_end,super_group_id,
                                version,created_at,updated_at)
            VALUES(?,?,?,?,?,?,?,clock_timestamp(),clock_timestamp())
            """,
            id,
            group.name(),
            group.prettyName(),
            firstYear,
            secondYear,
            group.superGroup(),
            versionIncrement);
      } else {
        this.db.update(
            """
            UPDATE g_group SET e_name=?,pretty_name=?,year_start=?,year_end=?,super_group_id=?,
                   version=coalesce(version,0)+?,updated_at=clock_timestamp()
            WHERE group_id=?
            """,
            group.name(),
            group.prettyName(),
            firstYear,
            secondYear,
            group.superGroup(),
            versionIncrement,
            id);
      }
      applyRosterChanges(id, group.members());
    } catch (DataIntegrityViolationException e) {
      throw refusalOf(e);
    }
  }

  Optional<Integer> lockVersion(GroupId id) {
    return this.db.find(
        "SELECT version FROM g_group WHERE group_id=? FOR NO KEY UPDATE",
        row -> row.number("version"),
        id);
  }

  /** Memberships that stay the same are not touched. */
  private void applyRosterChanges(GroupId group, List<Member> members) {
    var users = members.stream().map(Member::user).toList();
    var posts = members.stream().map(Member::post).toList();
    var names = members.stream().map(Member::unofficialPostName).toList();
    this.db.update(
        """
        DELETE FROM g_membership
        WHERE group_id=?
          AND (user_id,post_id) NOT IN (SELECT * FROM unnest(?::uuid[],?::uuid[]))
        """,
        group,
        users,
        posts);
    this.db.update(
        """
        INSERT INTO g_membership(group_id,user_id,post_id,unofficial_post_name,created_at)
        SELECT ?,user_id,post_id,name,now()
        FROM (SELECT user_id,post_id,nullif(name,'') AS name
              FROM unnest(?::uuid[],?::uuid[],?::text[]) AS form(user_id,post_id,name)
              EXCEPT
              SELECT user_id,post_id,unofficial_post_name FROM g_membership WHERE group_id=?) changed
        ON CONFLICT (user_id,group_id,post_id)
        DO UPDATE SET unofficial_post_name=excluded.unofficial_post_name
        """,
        group,
        users,
        posts,
        names,
        group);
  }

  private static RuntimeException refusalOf(DataIntegrityViolationException e) {
    if (violates(e, "g_group_e_name_key")) return nameTaken();
    if (violates(e, "g_group_super_group_id_fkey")) {
      return Refusal.field("superGroupId", "Choose a super group");
    }
    if (violates(e, "g_membership_user_id_fkey") || violates(e, "g_membership_post_id_fkey")) {
      return Refusal.notPossible(
          "A member or post no longer exists. Reload the page and try again.");
    }
    return e;
  }

  private static Refusal nameTaken() {
    return Refusal.field("name", "Group with name already exists");
  }

  @Transactional
  public void delete(GroupId id) {
    if (this.db.update("DELETE FROM g_group WHERE group_id=?", id) == 0) throw notFound();
  }

  /**
   * What the caller wants to call one of their posts, and what the page showed before. Both can be
   * empty.
   */
  record PostName(PostId post, String loaded, String wanted) {}

  /** Returns the new version of the group, unless there was nothing to change. */
  @Transactional
  public OptionalInt nameMyPosts(GroupId group, List<PostName> names) {
    if (names.isEmpty()) return OptionalInt.empty();
    int version = lockAndIncrementVersion(group);
    var posts = names.stream().map(PostName::post).toList();
    int changed =
        this.db.update(
            """
            UPDATE g_membership m SET unofficial_post_name=nullif(form.wanted,'')
            FROM unnest(?::uuid[],?::text[],?::text[]) AS form(post_id,loaded,wanted)
            WHERE m.group_id=? AND m.user_id=? AND m.post_id=form.post_id
              AND coalesce(m.unofficial_post_name,'')=form.loaded
            """,
            posts,
            names.stream().map(PostName::loaded).toList(),
            names.stream().map(PostName::wanted).toList(),
            group,
            Caller.me());
    if (changed == names.size()) return OptionalInt.of(version);

    int mine =
        this.db.get(
            """
            SELECT count(*) AS mine FROM g_membership
            WHERE group_id=? AND user_id=? AND post_id = ANY (?)
            """,
            row -> row.number("mine"),
            group,
            Caller.me(),
            posts);
    if (mine < names.size()) throw notYourPost();
    throw Refusal.changed(
        "Someone else changed your unofficial post name since this page was loaded, so nothing was"
            + " saved. Reload the page to see it, then make your changes again.");
  }

  static Refusal notYourPost() {
    return Refusal.notFound("You don't have that post in the group");
  }

  /** Others who want to change the group then wait until this transaction ends. */
  @Transactional(propagation = Propagation.MANDATORY)
  public int lockAndIncrementVersion(GroupId id) {
    return this.db
        .find(
            """
            UPDATE g_group SET version=coalesce(version,0)+1,updated_at=clock_timestamp()
            WHERE group_id=? RETURNING version
            """,
            row -> row.number("version"),
            id)
        .orElseThrow(Groups::notFound);
  }
}
