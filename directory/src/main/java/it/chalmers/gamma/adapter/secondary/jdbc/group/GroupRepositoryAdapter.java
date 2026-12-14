package it.chalmers.gamma.adapter.secondary.jdbc.group;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupMember;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.ArrayList;
import java.util.Comparator;
import java.util.HashMap;
import java.util.List;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import java.util.stream.Gatherers;
import java.util.stream.Stream;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class GroupRepositoryAdapter implements GroupRepository {
  private final JdbcTemplate db;

  public GroupRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  @Override
  public boolean isEmpty() {
    return !exists(db, "SELECT 1 FROM g_group");
  }

  @Override
  public Optional<Group> get(GroupId id) {
    return db.query(
        """
        SELECT g.group_id,g.version,g.e_name,g.pretty_name,g.year_start,g.year_end,g.created_at,
               g.super_group_id,i.avatar_uri,i.banner_uri,m.user_id,m.post_id,m.unofficial_post_name
        FROM g_group g
        LEFT JOIN g_group_images_uri i ON i.group_id=g.group_id
        LEFT JOIN g_membership m ON m.group_id=g.group_id
        WHERE g.group_id=?
        """,
        rows -> {
          if (!rows.next()) return Optional.empty();
          var group = header(rows);
          var members = new ArrayList<GroupMember>();
          do {
            var user = uuid(rows, "user_id");
            if (user != null) {
              members.add(
                  new GroupMember(
                      new UserId(user),
                      new PostId(uuid(rows, "post_id")),
                      new UnofficialPostName(rows.getString("unofficial_post_name"))));
            }
          } while (rows.next());
          return Optional.of(group.withGroupMembers(members));
        },
        id.value());
  }

  private static Group header(ResultSet r) throws SQLException {
    return new Group(
        new GroupId(uuid(r, "group_id")),
        r.getInt("version"),
        new Name(r.getString("e_name")),
        new PrettyName(r.getString("pretty_name")),
        GroupYears.of(
            r.getObject("year_start", Integer.class), r.getObject("year_end", Integer.class)),
        new SuperGroupId(uuid(r, "super_group_id")),
        List.of(),
        Optional.ofNullable(r.getString("avatar_uri")).map(ImageUri::new),
        Optional.ofNullable(r.getString("banner_uri")).map(ImageUri::new),
        instant(r, "created_at"));
  }

  @Override
  public void save(Group group) {
    save(group, Revision.SINGLE);
  }

  @Override
  public void save(Group group, Revision revision) {
    int increment =
        switch (revision) {
          case SINGLE -> 1;
          case DETAILS_AND_ROSTER -> 2;
        };
    var id = group.id().value();
    try {
      var stored =
          one(
              db,
              "SELECT version FROM g_group WHERE group_id=? FOR NO KEY UPDATE",
              (r, n) -> r.getInt(1),
              id);
      var start = group.years().map(GroupYears::start).orElse(null);
      var end = group.years().map(GroupYears::end).orElse(null);
      if (isNew(stored, group.version())) {
        db.update(
            """
            INSERT INTO g_group(group_id,e_name,pretty_name,year_start,year_end,super_group_id,version,created_at,updated_at)
            VALUES(?,?,?,?,?,?,?,clock_timestamp(),clock_timestamp())
            """,
            id,
            group.name().value(),
            group.prettyName().value(),
            start,
            end,
            group.superGroupId().value(),
            increment);
      } else {
        db.update(
            """
            UPDATE g_group SET e_name=?,pretty_name=?,year_start=?,year_end=?,super_group_id=?,version=coalesce(version, 0)+?,updated_at=clock_timestamp()
            WHERE group_id=?
            """,
            group.name().value(),
            group.prettyName().value(),
            start,
            end,
            group.superGroupId().value(),
            increment,
            id);
      }
      syncRoster(group);
      storeImages(id, group.avatarUri(), group.bannerUri());
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_group_super_group_id_fkey"))
        throw new SuperGroupNotFoundRuntimeException();
      if (violates(e, "g_group_e_name_key")) throw new GroupNameAlreadyExistsRuntimeException();
      if (violates(e, "g_membership_user_id_fkey")) throw new UserNotFoundRuntimeException();
      if (violates(e, "g_membership_post_id_fkey")) throw new PostNotFoundRuntimeException();
      throw e;
    }
  }

  private void syncRoster(Group group) {
    var id = group.id().value();
    var previous = new HashMap<GroupMember.Assignment, UnofficialPostName>();
    db.query(
        "SELECT user_id,post_id,unofficial_post_name FROM g_membership WHERE group_id=?",
        (RowCallbackHandler)
            row ->
                previous.put(
                    new GroupMember.Assignment(
                        new UserId(uuid(row, "user_id")), new PostId(uuid(row, "post_id"))),
                    new UnofficialPostName(row.getString("unofficial_post_name"))),
        id);
    var changes = group.rosterChangesSince(previous);
    applyBatches(
        "DELETE FROM g_membership WHERE group_id=? AND user_id=? AND post_id=?",
        changes.removed().stream()
            .map(assignment ->
                new Object[] {id, assignment.userId().value(), assignment.postId().value()}));
    applyBatches(
        """
        INSERT INTO g_membership(group_id,user_id,post_id,unofficial_post_name,created_at) VALUES(?,?,?,?,now())
        ON CONFLICT (user_id,group_id,post_id) DO UPDATE SET unofficial_post_name=excluded.unofficial_post_name
        """,
        changes.changed().entrySet().stream()
            .map(entry ->
                new Object[] {
                  id,
                  entry.getKey().userId().value(),
                  entry.getKey().postId().value(),
                  entry.getValue().value()
                }));
  }

  private void applyBatches(String sql, Stream<Object[]> assignments) {
    assignments.gather(Gatherers.windowFixed(256)).forEach(batch -> db.batchUpdate(sql, batch));
  }

  @Override
  public void delete(GroupId id) throws GroupNotFoundException {
    if (db.update("DELETE FROM g_group WHERE group_id=?", id.value()) == 0)
      throw new GroupNotFoundException();
  }

  private int advance(GroupId id) throws GroupNotFoundException {
    return one(
            db,
            "UPDATE g_group SET version=coalesce(version, 0)+1,updated_at=clock_timestamp() WHERE group_id=? RETURNING version",
            (r, n) -> r.getInt(1),
            id.value())
        .orElseThrow(GroupNotFoundException::new);
  }

  @Override
  public OptionalInt changeUnofficialPostNames(
      GroupId group, UserId user, List<UnofficialPostNameChange> changes)
      throws GroupNotFoundException {
    if (changes.isEmpty()) return OptionalInt.empty();
    int version = advance(group);
    for (var change :
        changes.stream().sorted(Comparator.comparing(item -> item.postId().value())).toList()) {
      int count =
          db.update(
              """
              UPDATE g_membership SET unofficial_post_name=? WHERE group_id=? AND post_id=? AND user_id=? AND coalesce(unofficial_post_name,'')=?
              """,
              change.to().value(),
              group.value(),
              change.postId().value(),
              user.value(),
              change.from());
      if (count == 0) {
        if (exists(
            db,
            "SELECT 1 FROM g_membership WHERE group_id=? AND post_id=? AND user_id=?",
            group.value(),
            change.postId().value(),
            user.value())) throw new StaleDomainObjectException();
        throw new PostNotFoundRuntimeException();
      }
    }
    return OptionalInt.of(version);
  }

  private void storeImages(UUID id, Optional<ImageUri> avatar, Optional<ImageUri> banner) {
    String a = avatar.map(ImageUri::value).orElse(null);
    String b = banner.map(ImageUri::value).orElse(null);
    if (db.update(
            "UPDATE g_group_images_uri SET avatar_uri=?,banner_uri=?,version=coalesce(version, 0)+1,updated_at=clock_timestamp() WHERE group_id=?",
            a,
            b,
            id)
        == 0) {
      db.update(
          "INSERT INTO g_group_images_uri(group_id,avatar_uri,banner_uri,version,created_at,updated_at) VALUES(?,?,?,1,now(),now())",
          id,
          a,
          b);
    }
  }

  @Override
  public ImageChange setAvatarUri(GroupId id, Optional<ImageUri> uri, Consumer<Group> mayChange)
      throws GroupNotFoundException {
    return changeImage(id, true, uri, mayChange);
  }

  @Override
  public ImageChange setBannerUri(GroupId id, Optional<ImageUri> uri, Consumer<Group> mayChange)
      throws GroupNotFoundException {
    return changeImage(id, false, uri, mayChange);
  }

  private ImageChange changeImage(
      GroupId id, boolean avatar, Optional<ImageUri> uri, Consumer<Group> mayChange)
      throws GroupNotFoundException {
    int version = advance(id);
    var group = get(id).orElseThrow(GroupNotFoundException::new);
    mayChange.accept(group);
    storeImages(id.value(), avatar ? uri : group.avatarUri(), avatar ? group.bannerUri() : uri);
    return new ImageChange(avatar ? group.avatarUri() : group.bannerUri(), uri, version);
  }
}
