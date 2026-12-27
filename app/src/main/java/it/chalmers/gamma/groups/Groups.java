package it.chalmers.gamma.groups;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.NO_HTML;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.atMost;
import static it.chalmers.gamma.platform.Rule.matches;
import static it.chalmers.gamma.platform.db.Db.violates;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.db.Db;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Groups {
  static final Rule NAME =
      all(
          NOT_EMPTY,
          matches(
              "^([0-9a-z\\-]{3,30})$",
              "Must be lowercase letters a - z, '-' and be of length between 3 - 30"));

  static final Rule UNOFFICIAL_POST_NAME = all(NO_HTML, atMost(50));

  private static final int DETAILS_AND_ROSTER_VERSION_INCREMENT = 2;
  private static final String DELETED = "This group no longer exists. Your changes were not saved.";

  public record Details(
      String name,
      String prettyName,
      Optional<GroupYears> years,
      SuperGroupId superGroup,
      List<Member> members) {
    private List<UserId> usersInRosterOrder() {
      return this.members.stream().map(Member::user).toList();
    }
  }

  public record Member(UserId user, PostId post, String unofficialPostName) {}

  private final Db db;
  private final People people;

  Groups(Db db, People people) {
    this.db = db;
    this.people = people;
  }

  static GroupId id(String text) {
    return new GroupId(Id.parse(text, Groups::notFound));
  }

  static Refusal notFound() {
    return Refusal.notFound("Group not found");
  }

  GroupId requireExistingId(String text) {
    var id = id(text);
    if (!exists(id)) throw notFound();
    return id;
  }

  private boolean exists(GroupId id) {
    return this.db.exists("SELECT 1 FROM g_group WHERE group_id=?", id);
  }

  public List<GroupSummary> list() {
    return this.db.list(
        GroupSummary.SELECT + " ORDER BY " + GroupSummary.NEWEST_FIRST, GroupSummary::read);
  }

  public boolean areThereAny() {
    return this.db.exists("SELECT 1 FROM g_group");
  }

  @Transactional
  void create(GroupId id, Details group) {
    insert(id, group, DETAILS_AND_ROSTER_VERSION_INCREMENT);
  }

  @Transactional
  public void addMock(GroupId id, Details group) {
    insert(id, group, 1);
  }

  private void insert(GroupId id, Details group, int firstVersion) {
    var users = group.usersInRosterOrder();
    this.people.lockReferences(users);
    try {
      this.db.update(
          """
          INSERT INTO g_group(group_id,e_name,pretty_name,year_start,year_end,super_group_id,
                              version,created_at,updated_at)
          VALUES(?,?,?,?,?,?,?,clock_timestamp(),clock_timestamp())
          """,
          id,
          group.name(),
          group.prettyName(),
          group.years().map(GroupYears::start),
          group.years().map(GroupYears::end),
          group.superGroup(),
          firstVersion);
      applyRosterChanges(id, users, group.members());
    } catch (DataIntegrityViolationException e) {
      throw refusalOf(e);
    }
  }

  @Transactional
  void change(GroupId id, int version, Details group) {
    if (!exists(id)) throw Refusal.notFound(DELETED);
    if (this.db.exists("SELECT 1 FROM g_group WHERE e_name=? AND group_id<>?", group.name(), id)) {
      throw nameTaken();
    }
    if (!lockGroup(id)) throw Refusal.changed(DELETED);
    var users = group.usersInRosterOrder();
    lockCurrentAndNewMembers(id, users);
    try {
      this.db.updateOne(
          """
          UPDATE g_group SET e_name=?,pretty_name=?,year_start=?,year_end=?,super_group_id=?,
                 version=coalesce(version,0)+?,updated_at=clock_timestamp()
          WHERE group_id=? AND coalesce(version,0)=?
          """,
          group.name(),
          group.prettyName(),
          group.years().map(GroupYears::start),
          group.years().map(GroupYears::end),
          group.superGroup(),
          DETAILS_AND_ROSTER_VERSION_INCREMENT,
          id,
          version);
      applyRosterChanges(id, users, group.members());
    } catch (DataIntegrityViolationException e) {
      throw refusalOf(e);
    }
  }

  @Transactional(propagation = Propagation.MANDATORY)
  void lockExisting(GroupId id) {
    if (!lockGroup(id)) throw notFound();
  }

  private boolean lockGroup(GroupId id) {
    return this.db
        .find("SELECT 1 FROM g_group WHERE group_id=? FOR NO KEY UPDATE", row -> true, id)
        .isPresent();
  }

  private void lockCurrentAndNewMembers(GroupId group, List<UserId> incoming) {
    var current =
        this.db.list(
            "SELECT user_id FROM g_membership WHERE group_id=?",
            row -> new UserId(row.uuid("user_id")),
            group);
    var affected = new HashSet<>(current);
    affected.addAll(incoming);
    this.people.lockReferences(affected);
  }

  private void applyRosterChanges(GroupId group, List<UserId> users, List<Member> members) {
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
  void delete(GroupId id) {
    lockExisting(id);
    lockCurrentAndNewMembers(id, List.of());
    this.db.update("DELETE FROM g_group WHERE group_id=?", id);
  }

  record PostName(PostId post, String loaded, String wanted) {}

  @Transactional
  OptionalInt nameMyPosts(GroupId group, List<PostName> names) {
    if (names.isEmpty()) return OptionalInt.empty();
    int version = lockAndIncrementVersion(group);
    var me = Caller.me();
    this.people.lockReferences(List.of(me));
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
            me);
    if (changed == names.size()) return OptionalInt.of(version);

    int mine =
        this.db.get(
            """
            SELECT count(*) AS mine FROM g_membership
            WHERE group_id=? AND user_id=? AND post_id = ANY (?)
            """,
            row -> row.number("mine"),
            group,
            me,
            posts);
    if (mine < names.size()) throw notYourPost();
    throw Refusal.changed(
        "Someone else changed your unofficial post name since this page was loaded, so nothing was"
            + " saved. Reload the page to see it, then make your changes again.");
  }

  static Refusal notYourPost() {
    return Refusal.notFound("You don't have that post in the group");
  }

  @Transactional(propagation = Propagation.MANDATORY)
  int lockAndIncrementVersion(GroupId id) {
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
