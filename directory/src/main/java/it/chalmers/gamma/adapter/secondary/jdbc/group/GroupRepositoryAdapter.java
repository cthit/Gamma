package it.chalmers.gamma.adapter.secondary.jdbc.group;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.SuperGroupRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.user.VisibleProfiles;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupMember;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.group.domain.UserMembership;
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
import java.util.LinkedHashMap;
import java.util.List;
import java.util.Map;
import java.util.Objects;
import java.util.Optional;
import java.util.OptionalInt;
import java.util.UUID;
import java.util.function.Consumer;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.jdbc.core.RowCallbackHandler;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class GroupRepositoryAdapter implements GroupRepository {
  private final JdbcTemplate db;
  private final VisibleProfiles accounts;

  public GroupRepositoryAdapter(JdbcTemplate db, VisibleProfiles accounts) {
    this.db = db;
    this.accounts = accounts;
  }

  private static final String SELECT =
      """
      SELECT g.group_id, g.version, g.e_name, g.pretty_name, g.year_start, g.year_end, g.created_at,
             i.avatar_uri, i.banner_uri, m.unofficial_post_name, %s, %s, %s
        FROM g_group g
        JOIN (%s) ON s.super_group_id = g.super_group_id
        LEFT JOIN g_group_images_uri i ON i.group_id = g.group_id
        LEFT JOIN g_membership m ON m.group_id = g.group_id
        LEFT JOIN (%s) ON p.post_id = m.post_id
        LEFT JOIN (%s) ON u.user_id = m.user_id
      """
          .formatted(
              SuperGroupRepositoryAdapter.COLUMNS,
              PostRepositoryAdapter.COLUMNS,
              VisibleProfiles.COLUMNS,
              SuperGroupRepositoryAdapter.FROM,
              PostRepositoryAdapter.FROM,
              VisibleProfiles.FROM);

  private static Group header(ResultSet r) throws SQLException {
    return new Group(
        new GroupId(uuid(r, "group_id")),
        r.getInt("version"),
        new Name(r.getString("e_name")),
        new PrettyName(r.getString("pretty_name")),
        GroupYears.of(
            r.getObject("year_start", Integer.class), r.getObject("year_end", Integer.class)),
        SuperGroupRepositoryAdapter.read(r, 0),
        List.of(),
        Optional.ofNullable(r.getString("avatar_uri")).map(ImageUri::new),
        Optional.ofNullable(r.getString("banner_uri")).map(ImageUri::new),
        instant(r, "created_at"));
  }

  private List<Group> groups(String filter, Object... args) {
    Map<UUID, Group> groups = new LinkedHashMap<>();
    Map<UUID, List<GroupMember>> rosters = new HashMap<>();
    db.query(
        SELECT + filter,
        (RowCallbackHandler)
            r -> {
              UUID id = uuid(r, "group_id");
              if (!groups.containsKey(id)) {
                groups.put(id, header(r));
                rosters.put(id, new ArrayList<>());
              }
              if (uuid(r, "user_id") != null) {
                var user = accounts.visible(r);
                if (user.isPresent())
                  rosters
                      .get(id)
                      .add(
                          new GroupMember(
                              PostRepositoryAdapter.read(r, 0),
                              new UnofficialPostName(r.getString("unofficial_post_name")),
                              user.get()));
              }
            },
        args);
    return groups.values().stream()
        .map(group -> {
          var members = rosters.get(group.id().value());
          members.sort(Comparator.comparingInt(member -> member.post().order().value()));
          return group.withGroupMembers(members);
        })
        .toList();
  }

  @Override
  public List<Group> getAll() {
    return groups("");
  }

  @Override
  public List<Group> getAllBySuperGroup(SuperGroupId id) {
    return groups(" WHERE g.super_group_id=?", id.value());
  }

  @Override
  public List<Group> getAllByPost(PostId post) {
    return groups(
        " WHERE EXISTS(SELECT 1 FROM g_membership held WHERE held.group_id=g.group_id AND held.post_id=?)",
        post.value());
  }

  @Override
  public List<Group> getAllByMember(UserId user) {
    return groups(
        " WHERE EXISTS(SELECT 1 FROM g_membership held WHERE held.group_id=g.group_id AND held.user_id=?)",
        user.value());
  }

  @Override
  public List<UserMembership> getAllByUser(UserId id) {
    Map<UUID, Group> byId = new HashMap<>();
    for (var group : getAllByMember(id)) byId.put(group.id().value(), group);
    return db
        .query(
            "SELECT m.group_id,m.unofficial_post_name,"
                + PostRepositoryAdapter.COLUMNS
                + " FROM g_membership m JOIN ("
                + PostRepositoryAdapter.FROM
                + ") ON p.post_id=m.post_id WHERE m.user_id=?",
            (r, n) -> {
              Group group = byId.get(uuid(r, "group_id"));
              return group == null
                  ? null
                  : new UserMembership(
                      PostRepositoryAdapter.read(r, n),
                      group,
                      new UnofficialPostName(r.getString("unofficial_post_name")));
            },
            id.value())
        .stream()
        .filter(Objects::nonNull)
        .toList();
  }

  @Override
  public Optional<Group> get(GroupId id) {
    return groups(" WHERE g.group_id=?", id.value()).stream().findFirst();
  }

  @Override
  public Optional<Group> get(Name name) {
    return groups(" WHERE g.e_name=?", name.value()).stream().findFirst();
  }

  @Override
  public void save(Group group) {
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
            VALUES(?,?,?,?,?,?,1,clock_timestamp(),clock_timestamp())
            """,
            id,
            group.name().value(),
            group.prettyName().value(),
            start,
            end,
            group.superGroup().id().value());
      } else {
        db.update(
            """
            UPDATE g_group SET e_name=?,pretty_name=?,year_start=?,year_end=?,super_group_id=?,version=version+1,updated_at=clock_timestamp()
            WHERE group_id=?
            """,
            group.name().value(),
            group.prettyName().value(),
            start,
            end,
            group.superGroup().id().value(),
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
    db.batchUpdate(
        "DELETE FROM g_membership WHERE group_id=? AND user_id=? AND post_id=?",
        changes.removed(),
        256,
        (statement, assignment) -> {
          statement.setObject(1, id);
          statement.setObject(2, assignment.userId().value());
          statement.setObject(3, assignment.postId().value());
        });
    db.batchUpdate(
        """
        INSERT INTO g_membership(group_id,user_id,post_id,unofficial_post_name,created_at) VALUES(?,?,?,?,now())
        ON CONFLICT (user_id,group_id,post_id) DO UPDATE SET unofficial_post_name=excluded.unofficial_post_name
        """,
        changes.changed().entrySet(),
        256,
        (statement, entry) -> {
          statement.setObject(1, id);
          statement.setObject(2, entry.getKey().userId().value());
          statement.setObject(3, entry.getKey().postId().value());
          statement.setString(4, entry.getValue().value());
        });
  }

  @Override
  public void delete(GroupId id) throws GroupNotFoundException {
    if (db.update("DELETE FROM g_group WHERE group_id=?", id.value()) == 0)
      throw new GroupNotFoundException();
  }

  private int advance(GroupId id) throws GroupNotFoundException {
    return one(
            db,
            "UPDATE g_group SET version=version+1,updated_at=clock_timestamp() WHERE group_id=? RETURNING version",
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
            "UPDATE g_group_images_uri SET avatar_uri=?,banner_uri=?,version=version+1,updated_at=clock_timestamp() WHERE group_id=?",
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
