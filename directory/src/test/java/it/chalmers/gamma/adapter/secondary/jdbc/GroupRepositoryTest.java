package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.directory.JdbcDirectoryQueries;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.directory.GroupSummary;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupMember;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.image.domain.ImageUri;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.Order;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository.SuperGroupIsUsedException;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository.SuperGroupUsage;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.*;
import java.util.concurrent.*;
import java.util.stream.IntStream;
import org.junit.jupiter.api.*;

class GroupRepositoryTest extends DirectoryFixture {
  @Test
  void directoryDeletionHonorsClientAuthoritiesAndTheLastRestriction() throws Exception {
    var id = SuperGroupId.generate();
    parents.save(
        new SuperGroup(id, 0, new Name("other"), new PrettyName("Other"), type, new Text()));
    var uid = client("Demo", user).value();
    db.update(
        "INSERT INTO g_client_authority(client_uid,authority_name,created_at) VALUES(?,'admin',now())",
        uid);
    db.update(
        "INSERT INTO g_client_authority_super_group(super_group_id,client_uid,authority_name,created_at) VALUES(?,?,'admin',now())",
        id.value(),
        uid);
    db.update(
        "INSERT INTO g_client_restriction(client_uid,restriction_id,created_at) VALUES(?,?,now())",
        uid,
        UUID.randomUUID());
    db.update(
        "INSERT INTO g_client_restriction_super_group(super_group_id,restriction_id,created_at) VALUES(?,?,now())",
        id.value(),
        uid);
    assertEquals(
        SuperGroupUsage.CLIENT_AUTHORITIES,
        assertThrows(SuperGroupIsUsedException.class, () -> parents.delete(id)).usage());
    db.update("DELETE FROM g_client_authority WHERE client_uid=?", uid);
    assertEquals(
        SuperGroupUsage.ONLY_CLIENT_RESTRICTION,
        assertThrows(SuperGroupIsUsedException.class, () -> parents.delete(id)).usage());
    db.update(
        "INSERT INTO g_client_restriction_super_group(super_group_id,restriction_id,created_at) VALUES(?,?,now())",
        group.superGroupId().value(),
        uid);
    parents.delete(id);
    assertTrue(parents.get(id).isEmpty());
    assertEquals(
        1,
        db.queryForObject("SELECT count(*) FROM g_client_restriction_super_group", Integer.class));
  }

  @Test
  void aCombinedEditAdvancesTheTwoPublishedRevisionsInOneSave() {
    var fresh =
        Group.create(
            new Name("digit26"),
            new PrettyName("digIT"),
            Optional.of(GroupYears.single(2026)),
            group.superGroupId());
    groups.save(
        fresh.withGroupMembers(List.of(member(user, post))),
        GroupRepository.Revision.DETAILS_AND_ROSTER);
    var created = groups.get(fresh.id()).orElseThrow();
    assertEquals(2, created.version());
    assertTrue(created.hasMember(user));
    var revised =
        created.revise(
            created.version(),
            new Name("digit27"),
            created.prettyName(),
            Optional.of(GroupYears.single(2027)),
            created.superGroupId());
    groups.save(
        revised.withGroupMembers(List.of(member(hidden, post))),
        GroupRepository.Revision.DETAILS_AND_ROSTER);
    var updated = groups.get(fresh.id()).orElseThrow();
    assertEquals(4, updated.version());
    assertEquals("digIT 27", updated.displayName());
    assertTrue(updated.hasMember(hidden));
    assertFalse(updated.hasMember(user));
    assertThrows(
        StaleDomainObjectException.class,
        () -> groups.save(created, GroupRepository.Revision.DETAILS_AND_ROSTER));
  }

  @Test
  void aFailedCombinedEditLeavesNoNewGroupOrPartialRoster() {
    var invalid =
        Group.create(
                new Name("digit26"),
                new PrettyName("digIT"),
                Optional.empty(),
                group.superGroupId())
            .withGroupMembers(List.of(member(user, post), member(UserId.generate(), post)));
    assertThrows(
        GroupRepository.UserNotFoundRuntimeException.class,
        () -> groups.save(invalid, GroupRepository.Revision.DETAILS_AND_ROSTER));
    assertTrue(groups.get(invalid.id()).isEmpty());
  }

  @Test
  void newGroupStartsAtFirstVersion() {
    assertEquals(1, group.version());
    assertEquals(2, group.groupMembers().size());
  }

  @Test
  void theWriteModelHasEveryAssignmentEvenWhenThePublicReadHidesALockedAccount() {
    assertTrue(reload().hasMember(hidden));
    assertFalse(groups.isEmpty());
    var roster =
        new JdbcDirectoryQueries(db)
            .group(group.id().value(), DirectoryVisibility.PUBLIC)
            .orElseThrow();
    assertEquals(
        List.of(user.value()), roster.members().stream().map(row -> row.user().id()).toList());
  }

  @Test
  void unknownMemberAndParentLeaveThePriorGroupIntact() {
    var missingUser = group.withGroupMembers(List.of(member(UserId.generate(), post)));
    assertThrows(
        GroupRepository.UserNotFoundRuntimeException.class, () -> groups.save(missingUser));
    var missingParent =
        group.revise(
            group.version(),
            group.name(),
            group.prettyName(),
            group.years(),
            SuperGroupId.generate());
    assertThrows(
        GroupRepository.SuperGroupNotFoundRuntimeException.class, () -> groups.save(missingParent));
    assertEquals(group.version(), reload().version());
    assertEquals(2, reload().groupMembers().size());
  }

  @Test
  void byMemberReturnsTheEntireVisibleRoster() {
    var directory = new JdbcDirectoryQueries(db);
    assertEquals(
        2,
        directory
            .history(user.value(), DirectoryVisibility.ADMINISTRATOR)
            .getFirst()
            .members()
            .size());
    assertEquals(
        1, directory.history(user.value(), DirectoryVisibility.PUBLIC).getFirst().members().size());
  }

  @Test
  void byPostReturnsOneGroupEvenWithTwoHolders() {
    var holders =
        new JdbcDirectoryQueries(db).holders(post.id().value(), DirectoryVisibility.ADMINISTRATOR);
    assertEquals(1, holders.size());
    assertEquals(2, holders.getFirst().members().size());
  }

  @Test
  void thePostPageShowsTheNewestGroupOfASuperGroupEvenWhenNoOneThereHoldsThePost() {
    var directory = new JdbcDirectoryQueries(db);
    var held = post.id().value();
    assertEquals(
        Map.of(group.superGroupId().value(), group.id().value()),
        newestIds(directory.newestGroupsWhereHeld(held)));
    var later =
        Group.create(
            new Name("later"),
            new PrettyName("Later"),
            GroupYears.of(2090, null),
            group.superGroupId());
    groups.save(later, GroupRepository.Revision.DETAILS_AND_ROSTER);

    assertEquals(
        Map.of(group.superGroupId().value(), later.id().value()),
        newestIds(withinQueries(1, () -> directory.newestGroupsWhereHeld(held))));
    assertTrue(directory.newestGroupsWhereHeld(UUID.randomUUID()).isEmpty());
  }

  private static Map<UUID, UUID> newestIds(Map<UUID, GroupSummary> newest) {
    var ids = new HashMap<UUID, UUID>();
    newest.forEach((superGroup, shown) -> ids.put(superGroup, shown.id()));
    return ids;
  }

  @Test
  void aLegacyGroupWithoutAVersionCannotBeOverwrittenByAnEarlierEdit() throws Exception {
    db.update("UPDATE g_group SET version=NULL");
    var before = reload();
    groups.setAvatarUri(group.id(), Optional.of(new ImageUri("new.png")), g -> {});
    assertThrows(StaleDomainObjectException.class, () -> groups.save(before));
    assertEquals(1, reload().version());

    db.update("UPDATE g_group SET version=NULL");
    var unversioned = reload();
    groups.save(unversioned, GroupRepository.Revision.DETAILS_AND_ROSTER);
    assertEquals(2, reload().version());
  }

  @Test
  void theFirstEditOfAnUnversionedParentOrPostAdvancesItsVersion() throws Exception {
    db.update("UPDATE g_super_group SET version=NULL");
    db.update("UPDATE g_post SET version=NULL");
    var parent = parents.get(group.superGroupId()).orElseThrow();
    var position = posts.get(post.id()).orElseThrow();
    parents.save(parent);
    rename(position);
    assertThrows(StaleDomainObjectException.class, () -> parents.save(parent));
    assertThrows(StaleDomainObjectException.class, () -> rename(position));
  }

  @Test
  void aStaleGroupCannotOverwriteAnotherEdit() {
    groups.save(group.withGroupMembers(List.of()));
    assertThrows(StaleDomainObjectException.class, () -> groups.save(group));
    assertTrue(reload().groupMembers().isEmpty());
  }

  @Test
  void aDeletedGroupCannotBeRecreatedByAnEdit() throws Exception {
    groups.delete(group.id());
    assertThrows(StaleDomainObjectException.class, () -> groups.save(group));
  }

  @Test
  void concurrentSavesAcceptOnlyOneWriter() throws Exception {
    var start = new CyclicBarrier(2);
    Callable<Boolean> save =
        () -> {
          start.await(5, TimeUnit.SECONDS);
          try {
            groups.save(group);
            return true;
          } catch (StaleDomainObjectException stale) {
            return false;
          }
        };
    try (var pool = Executors.newVirtualThreadPerTaskExecutor()) {
      var first = pool.submit(save);
      var second = pool.submit(save);
      assertNotEquals(first.get(10, TimeUnit.SECONDS), second.get(10, TimeUnit.SECONDS));
    }
    assertEquals(group.version() + 1, reload().version());
  }

  @Test
  void rosterWritesAndRemovalsContinuePastTheFirstBatch() {
    var assignments = new ArrayList<GroupMember>();
    for (int n = 0; n < 257; n++) {
      var position = addPost(n + 2);
      var title = n % 2 == 0 ? UnofficialPostName.none() : new UnofficialPostName("Team " + n);
      assignments.add(new GroupMember(user, position.id(), title));
    }
    groups.save(group.withGroupMembers(assignments));
    var expanded = reload();
    assertEquals(Set.copyOf(assignments), Set.copyOf(expanded.groupMembers()));
    groups.save(expanded.withGroupMembers(List.of()));
    assertTrue(reload().groupMembers().isEmpty());
  }

  @Test
  void replacingMembersOnlyChangesRequestedAssignments() {
    var other = addPost(0);
    groups.save(group.withGroupMembers(List.of(member(user, post), member(user, other))));
    assertEquals(
        Set.of(other.id(), post.id()),
        Set.copyOf(reload().groupMembers().stream().map(GroupMember::postId).toList()));
    var directory = new JdbcDirectoryQueries(db);
    var memberships = directory.memberships(user);
    assertEquals(2, memberships.size());
    assertEquals(
        Set.of(other.id().value(), post.id().value()),
        Set.copyOf(memberships.stream().map(m -> m.post().id()).toList()));
    assertEquals(Set.of(group.superGroupId()), directory.superGroupsOf(user));
    assertTrue(directory.memberships(hidden).isEmpty());
    assertTrue(directory.superGroupsOf(hidden).isEmpty());
  }

  @Test
  void missingPostRollsBackGroupAndRosterChanges() throws Exception {
    var removed = addPost(2);
    posts.delete(removed.id());
    var edited = group.withGroupMembers(List.of(member(user, removed)));
    assertThrows(GroupRepository.PostNotFoundRuntimeException.class, () -> groups.save(edited));
    assertEquals(2, reload().groupMembers().size());
    assertEquals(group.version(), reload().version());
  }

  @Test
  void renamingOnAPartialRosterKeepsLockedMembers() throws Exception {
    assertEquals(
        group.version() + 1,
        groups
            .changeUnofficialPostNames(group.id(), user, List.of(rename(post, "")))
            .orElseThrow());
    assertEquals(
        "Captain",
        reload().groupMembers().stream()
            .filter(m -> m.userId().equals(user))
            .findFirst()
            .orElseThrow()
            .unofficialPostName()
            .value());
    assertEquals(2, reload().groupMembers().size());
    assertEquals(
        UnofficialPostName.none().value(),
        new JdbcDirectoryQueries(db).memberships(hidden).getFirst().unofficialPostName());
  }

  @Test
  void emptyRenameDoesNotAdvanceTheVersion() throws Exception {
    assertTrue(groups.changeUnofficialPostNames(group.id(), user, List.of()).isEmpty());
    assertEquals(group.version(), reload().version());
  }

  @Test
  void conflictingNameRollsBackTheWholeBatch() {
    var second = addPost(2);
    groups.save(group.withGroupMembers(List.of(member(user, post), member(user, second))));
    var before = reload();
    var ordered = new ArrayList<>(List.of(post, second));
    ordered.sort(Comparator.comparing(p -> p.id().value()));
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            groups.changeUnofficialPostNames(
                group.id(),
                user,
                List.of(rename(ordered.getLast(), "Changed"), rename(ordered.getFirst(), ""))));
    assertEquals(before, reload());
  }

  @Test
  void aMissingAssignmentIsDifferentFromAConflict() {
    var other = addPost(2);
    assertThrows(
        GroupRepository.PostNotFoundRuntimeException.class,
        () -> groups.changeUnofficialPostNames(group.id(), user, List.of(rename(other, ""))));
    assertEquals(group.version(), reload().version());
  }

  @Test
  void renamingInAMissingGroupFails() {
    assertThrows(
        GroupRepository.GroupNotFoundException.class,
        () ->
            groups.changeUnofficialPostNames(GroupId.generate(), user, List.of(rename(post, ""))));
  }

  @Test
  void aRefusedImageChangeRollsBackTheVersion() {
    assertThrows(
        SecurityException.class,
        () ->
            groups.setBannerUri(
                group.id(),
                Optional.of(new ImageUri("banner.png")),
                locked -> {
                  assertEquals(group.id(), locked.id());
                  throw new SecurityException();
                }));
    assertEquals(group, reload());
  }

  @Test
  void replacingAnImageReportsItsPreviousValueAndRetainsOtherImages() throws Exception {
    var avatar = Optional.of(new ImageUri("avatar.png"));
    var banner = Optional.of(new ImageUri("banner.png"));
    groups.setAvatarUri(group.id(), avatar, g -> {});
    groups.setBannerUri(group.id(), banner, g -> {});
    var result = groups.setAvatarUri(group.id(), Optional.empty(), g -> {});
    assertEquals(avatar, result.replaced());
    assertEquals(banner, reload().bannerUri());
    assertEquals(result.groupVersion(), reload().version());
    assertEquals(2, reload().groupMembers().size());
  }

  @Test
  void postChangesRejectStaleCopiesAndLeaveThePositionAlone() throws Exception {
    var other = addPost(2);
    posts.setOrder(List.of(other.id(), post.id()), Optional.empty());
    rename(post);
    assertThrows(StaleDomainObjectException.class, () -> rename(post));
    assertEquals(1, posts.get(post.id()).orElseThrow().order().value());
    assertEquals(post.version() + 1, posts.get(post.id()).orElseThrow().version());
    assertEquals(other, posts.get(other.id()).map(p -> withOrder(p, 2)).orElseThrow());
  }

  @Test
  void deletingAnUnusedPostAlsoRemovesItsTranslationAndALaterEditFindsNothing() throws Exception {
    var unused = addPost(2);
    int before = db.queryForObject("SELECT count(*) FROM g_text", Integer.class);
    posts.delete(unused.id());
    assertEquals(before - 1, db.queryForObject("SELECT count(*) FROM g_text", Integer.class));
    assertThrows(PostRepository.PostNotFoundException.class, () -> rename(unused));
  }

  @Test
  void positionsStayConsecutiveWhenPostsAreDeletedAndCreated() throws Exception {
    var second = addPost(5);
    var third = addPost(5);
    posts.delete(second.id());
    var fourth = PostId.generate();
    posts.add(fourth, new Text("Ny", "New"), EmailPrefix.none());

    assertEquals(List.of(0, 1, 2), posts.getAll().stream().map(p -> p.order().value()).toList());
    assertEquals(
        List.of(post.id(), third.id(), fourth), posts.getAll().stream().map(Post::id).toList());
  }

  @Test
  void postsCreatedAtTheSameTimeGetDifferentPositions() throws Exception {
    int creators = 6;
    var start = new CountDownLatch(1);
    try (var pool = Executors.newFixedThreadPool(creators)) {
      var created = new ArrayList<Future<?>>();
      for (int n = 0; n < creators; n++) {
        created.add(
            pool.submit(() -> {
              start.await();
              posts.add(PostId.generate(), new Text("Ny", "New"), EmailPrefix.none());
              return null;
            }));
      }
      start.countDown();
      for (var done : created) done.get(30, TimeUnit.SECONDS);
    }

    assertEquals(
        IntStream.rangeClosed(0, creators).boxed().toList(),
        posts.getAll().stream().map(p -> p.order().value()).toList());
  }

  @Test
  void reorderingNeedsEveryPostExactlyOnce() throws Exception {
    var second = addPost(1);
    var third = addPost(1);
    var changed = PostRepository.PostsChangedException.class;
    assertThrows(changed, () -> reorder(List.of(post.id(), second.id())));
    assertThrows(changed, () -> reorder(List.of(post.id(), second.id(), second.id())));
    assertThrows(changed, () -> reorder(List.of(post.id(), second.id(), PostId.generate())));
    assertThrows(
        changed, () -> reorder(List.of(post.id(), second.id(), third.id(), PostId.generate())));

    reorder(List.of(third.id(), post.id(), second.id()));

    assertEquals(
        List.of(third.id(), post.id(), second.id()),
        posts.getAll().stream().map(Post::id).toList());
    assertEquals(List.of(0, 1, 2), posts.getAll().stream().map(p -> p.order().value()).toList());
    assertEquals(post.version(), posts.get(post.id()).orElseThrow().version());
  }

  private void reorder(List<PostId> order) throws PostRepository.PostsChangedException {
    posts.setOrder(order, Optional.empty());
  }

  @Test
  void aMoveMadeOnAnOrderSomeoneElseHasSinceChangedIsRefused() throws Exception {
    var second = addPost(1);
    var third = addPost(1);
    var shown = posts.getAll().stream().map(Post::id).toList();
    var theirs = List.of(third.id(), post.id(), second.id());
    posts.setOrder(theirs, Optional.of(shown));

    assertThrows(
        PostRepository.PostsChangedException.class,
        () -> posts.setOrder(List.of(second.id(), post.id(), third.id()), Optional.of(shown)));
    assertEquals(theirs, posts.getAll().stream().map(Post::id).toList());

    var mine = List.of(post.id(), third.id(), second.id());
    posts.setOrder(mine, Optional.of(theirs));
    assertEquals(mine, posts.getAll().stream().map(Post::id).toList());
  }

  @Test
  void aUsedPostCannotBeDeleted() {
    assertThrows(PostRepository.PostIsUsedException.class, () -> posts.delete(post.id()));
    assertEquals(2, reload().groupMembers().size());
  }

  private void rename(Post position) throws PostRepository.PostNotFoundException {
    posts.save(position.id(), position.version(), new Text("Ny", "New"), position.emailPrefix());
  }

  private static Post withOrder(Post position, int order) {
    return new Post(
        position.id(),
        position.version(),
        position.name(),
        position.emailPrefix(),
        new Order(order));
  }
}
