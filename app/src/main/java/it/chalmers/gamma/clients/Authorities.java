package it.chalmers.gamma.clients;

import static it.chalmers.gamma.platform.Rule.NOT_EMPTY;
import static it.chalmers.gamma.platform.Rule.all;
import static it.chalmers.gamma.platform.Rule.matches;
import static java.lang.String.CASE_INSENSITIVE_ORDER;
import static java.util.stream.Collectors.toSet;

import it.chalmers.gamma.access.ClientUid;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.Posts;
import it.chalmers.gamma.groups.SuperGroupId;
import it.chalmers.gamma.groups.SuperGroupSummary;
import it.chalmers.gamma.groups.SuperGroups;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Profiles;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.db.Db;
import it.chalmers.gamma.platform.db.Lock;
import it.chalmers.gamma.platform.db.Row;
import it.chalmers.gamma.platform.db.Snapshot;
import java.util.Collection;
import java.util.Comparator;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
import java.util.UUID;
import java.util.function.Function;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
public class Authorities {
  static final Rule NAME =
      all(
          NOT_EMPTY,
          matches(
              "^([0-9a-z]{2,30})$",
              "Authority name must only contain lowercase letters a-z and digits 0-9, and be between"
                  + " 2 and 30 characters long"));

  private record Stored(String name, AuthorityMembers members) {}

  private static final String SELECT =
      """
      SELECT a.authority_name,
             ARRAY(SELECT m.super_group_id::text FROM g_client_authority_super_group m
                   WHERE m.client_uid=a.client_uid AND m.authority_name=a.authority_name
             ) AS super_groups,
             ARRAY(SELECT m.super_group_id||' '||m.post_id
                   FROM g_client_authority_super_group_post m
                   WHERE m.client_uid=a.client_uid AND m.authority_name=a.authority_name
             ) AS posts,
             ARRAY(SELECT m.user_id::text FROM g_client_authority_user m
                   WHERE m.client_uid=a.client_uid AND m.authority_name=a.authority_name
             ) AS people
      FROM g_client_authority a WHERE a.client_uid=?
      """;

  private final Db db;
  private final SuperGroups superGroups;
  private final Posts posts;
  private final People people;
  private final Profiles profiles;

  Authorities(Db db, SuperGroups superGroups, Posts posts, People people, Profiles profiles) {
    this.db = db;
    this.superGroups = superGroups;
    this.posts = posts;
    this.people = people;
    this.profiles = profiles;
  }

  List<String> names(ClientUid client) {
    return this.db.list(
        "SELECT authority_name FROM g_client_authority WHERE client_uid=?",
        row -> row.text("authority_name"),
        client);
  }

  List<String> namesOf(UserId user, ClientUid client) {
    return this.db.list(
        """
        WITH held AS (SELECT super_group_id,post_id FROM g_directory_assignment WHERE user_id=?)
        SELECT authority_name FROM g_client_authority_user WHERE client_uid=? AND user_id=?
        UNION
        SELECT authority_name FROM g_client_authority_super_group
        JOIN held USING(super_group_id) WHERE client_uid=?
        UNION
        SELECT authority_name FROM g_client_authority_super_group_post
        JOIN held USING(super_group_id,post_id) WHERE client_uid=?
        """,
        row -> row.text("authority_name"),
        user,
        client,
        user,
        client,
        client);
  }

  List<Authority> list(ClientUid client) {
    return describe(this.db.list(SELECT, Authorities::read, client));
  }

  @Snapshot
  public Optional<Authority> find(ClientUid client, String name) {
    return describe(stored(client, name).stream().toList()).stream().findFirst();
  }

  private Optional<Stored> stored(ClientUid client, String name) {
    return this.db.find(SELECT + " AND a.authority_name=?", Authorities::read, client, name);
  }

  private static Stored read(Row row) {
    return new Stored(
        row.text("authority_name"),
        new AuthorityMembers(
            row.texts("super_groups").stream()
                .map(UUID::fromString)
                .map(SuperGroupId::new)
                .collect(toSet()),
            row.texts("posts").stream().map(Authorities::readPost).collect(toSet()),
            row.texts("people").stream().map(UUID::fromString).map(UserId::new).collect(toSet())));
  }

  private static AuthorityMembers.PostIn readPost(String ids) {
    var both = ids.split(" ");
    return new AuthorityMembers.PostIn(
        new SuperGroupId(UUID.fromString(both[0])), new PostId(UUID.fromString(both[1])));
  }

  private List<Authority> describe(List<Stored> authorities) {
    var superGroups = this.superGroups.find(ids(authorities, AuthorityMembers::allSuperGroups));
    var posts = this.posts.find(ids(authorities, AuthorityMembers::allPosts));
    var people = this.profiles.find(ids(authorities, AuthorityMembers::people));
    return authorities.stream()
        .map(authority ->
            new Authority(
                authority.name(),
                authority.members().superGroups().stream()
                    .map(superGroups::get)
                    .sorted(
                        Comparator.comparing(SuperGroupSummary::prettyName, CASE_INSENSITIVE_ORDER))
                    .toList(),
                authority.members().posts().stream()
                    .map(pair ->
                        new Authority.PostIn(
                            superGroups.get(pair.superGroup()), posts.get(pair.post())))
                    .sorted(
                        Comparator.comparing(
                                (Authority.PostIn pair) -> pair.superGroup().prettyName())
                            .thenComparing(pair -> pair.post().order()))
                    .toList(),
                authority.members().people().stream()
                    .filter(people::containsKey)
                    .map(people::get)
                    .sorted(Comparator.comparing(PublicProfile::nick, CASE_INSENSITIVE_ORDER))
                    .toList()))
        .toList();
  }

  private static <T> Set<T> ids(
      List<Stored> authorities, Function<AuthorityMembers, Set<T>> idsIn) {
    return authorities.stream()
        .map(Stored::members)
        .map(idsIn)
        .flatMap(Collection::stream)
        .collect(toSet());
  }

  @Transactional
  public void create(ClientUid client, String name, AuthorityMembers members) {
    this.people.lockReferences(members.people());
    int added;
    try {
      added =
          this.db.update(
              """
              INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,?,now())
              ON CONFLICT DO NOTHING
              """,
              client,
              name);
    } catch (DataIntegrityViolationException e) {
      if (Db.violates(e, "g_client_authority_client_uid_fkey")) throw Client.notFound();
      throw e;
    }
    if (added == 0) {
      throw Refusal.field(
          "name", "An authority with the name '" + name + "' already exists for this client");
    }
    lockAndCheckMembers(members);
    save(client, name, Set.of(), members);
  }

  @Transactional
  void setMembers(Client client, String name, AuthorityMembers loaded, AuthorityMembers members) {
    lockPeopleThenClientCascades(client, members.people());
    lockExistingAuthority(client.uid(), name);
    var before = stored(client.uid(), name).orElseThrow(Authorities::notFound).members();
    var visible = this.profiles.find(before.people()).keySet();
    var visibleBefore = new AuthorityMembers(before.superGroups(), before.posts(), visible);
    if (!visibleBefore.equals(loaded)) {
      throw Refusal.changed(
          "Someone else changed who has this authority since you started editing it, so nothing was"
              + " saved. Reload the page to see who has it now, then make your changes again.");
    }
    lockAndCheckMembers(members);
    save(client.uid(), name, visible, members);
  }

  private void lockPeopleThenClientCascades(Client client, Set<UserId> members) {
    var users = new HashSet<>(members);
    if (client.owner() != null) users.add(client.owner());
    this.people.lockReferences(users);
    this.db.lockShared(Lock.CLIENT_CASCADES);
  }

  private void lockExistingAuthority(ClientUid client, String name) {
    var locked =
        this.db.list(
            "SELECT 1 FROM g_client_authority WHERE client_uid=? AND authority_name=? FOR UPDATE",
            row -> 1,
            client,
            name);
    if (locked.isEmpty()) throw notFound();
  }

  private void lockAndCheckMembers(AuthorityMembers members) {
    if (!this.superGroups.lockAllReferences(members.allSuperGroups())) {
      throw unknownMember("A super group was not found.");
    }
    if (!this.posts.lockAllReferences(members.allPosts())) {
      throw unknownMember("A post was not found.");
    }
    if (this.profiles.find(members.people()).size() < members.people().size()) {
      throw unknownMember("A user was not found.");
    }
  }

  private static Refusal unknownMember(String problem) {
    return Refusal.field("members", problem);
  }

  private void save(
      ClientUid client, String name, Set<UserId> visiblePeopleBefore, AuthorityMembers members) {
    this.db.update(
        """
        DELETE FROM g_client_authority_user
        WHERE client_uid=? AND authority_name=? AND user_id = ANY (?)
        """,
        client,
        name,
        without(visiblePeopleBefore, members.people()));
    this.db.update(
        """
        INSERT INTO g_client_authority_user(client_uid,authority_name,user_id,created_at)
        SELECT ?,?,user_id,now() FROM unnest(?::uuid[]) AS added(user_id)
        ON CONFLICT DO NOTHING
        """,
        client,
        name,
        without(members.people(), visiblePeopleBefore));

    this.db.update(
        "DELETE FROM g_client_authority_super_group WHERE client_uid=? AND authority_name=?",
        client,
        name);
    this.db.update(
        """
        INSERT INTO g_client_authority_super_group(client_uid,authority_name,super_group_id,
                                                   created_at)
        SELECT ?,?,super_group_id,now() FROM unnest(?::uuid[]) AS chosen(super_group_id)
        """,
        client,
        name,
        members.superGroups());

    this.db.update(
        "DELETE FROM g_client_authority_super_group_post WHERE client_uid=? AND authority_name=?",
        client,
        name);
    var posts = List.copyOf(members.posts());
    this.db.update(
        """
        INSERT INTO g_client_authority_super_group_post(client_uid,authority_name,super_group_id,
                                                        post_id,created_at)
        SELECT ?,?,super_group_id,post_id,now()
        FROM unnest(?::uuid[],?::uuid[]) AS chosen(super_group_id,post_id)
        """,
        client,
        name,
        posts.stream().map(AuthorityMembers.PostIn::superGroup).toList(),
        posts.stream().map(AuthorityMembers.PostIn::post).toList());
  }

  private static Set<UserId> without(Set<UserId> people, Set<UserId> others) {
    var rest = new HashSet<>(people);
    rest.removeAll(others);
    return rest;
  }

  @Transactional
  void delete(Client client, String name) {
    lockPeopleThenClientCascades(client, Set.of());
    int deleted =
        this.db.update(
            "DELETE FROM g_client_authority WHERE client_uid=? AND authority_name=?",
            client.uid(),
            name);
    if (deleted == 0) throw notFound();
  }

  private static Refusal notFound() {
    return Refusal.notFound("This authority was not found.");
  }
}
