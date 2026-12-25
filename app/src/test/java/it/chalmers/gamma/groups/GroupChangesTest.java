package it.chalmers.gamma.groups;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.groups.GroupFacade.UnofficialPostNameChange;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.platform.StaleDomainObjectException;
import it.chalmers.gamma.testing.DirectoryFixture;
import it.chalmers.gamma.testing.TestActor;
import java.util.List;
import java.util.Set;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class GroupChangesTest extends DirectoryFixture {
  private final TestActor actors = new TestActor();
  private final GammaUser me =
      new GammaUser(
          user,
          new Cid("alice"),
          new Nick("alice"),
          new FirstName("Test"),
          new LastName("Person"),
          new AcceptanceYear(2020),
          Language.EN,
          null);
  private GroupFacade facade;
  private Post second;

  @Override
  protected void configure() {
    super.configure();
    context.registerBean(AccessGuard.class, () -> new AccessGuard(actors, null));
    context.register(GroupFacade.class);
  }

  @BeforeEach
  void assignPosts() {
    actors.signIn(me.id(), false);
    facade = context.getBean(GroupFacade.class);
    second = addPost(2);
    groups.save(
        group.withGroupMembers(
            List.of(
                new GroupMember(user, post.id(), new UnofficialPostName("Chairman")),
                member(user, second),
                member(hidden, post))));
    group = reload();
  }

  @Test
  void aNewGroupWithAMemberWhosePostIsGoneIsNotCreated() {
    actors.signIn(me.id(), true);
    var details =
        new GroupFacade.NewGroup("digit-26", "digIT", null, null, group.superGroupId().value());
    var roster =
        List.of(
            new GroupFacade.ShallowMember(user.value(), post.id().value(), null),
            new GroupFacade.ShallowMember(hidden.value(), UUID.randomUUID(), null));
    assertThrows(
        GroupFacade.PostNotFoundRuntimeException.class,
        () -> facade.createWithMembers(details, roster));
    assertEquals(1, db.queryForObject("SELECT count(*) FROM g_group", Integer.class));
    assertEquals(3, db.queryForObject("SELECT count(*) FROM g_membership", Integer.class));
    assertEquals(group, reload());
  }

  @Test
  void aNameAnotherGroupTookSinceTheFormWasCheckedIsReportedAsTaken() {
    actors.signIn(me.id(), true);
    var parent = group.superGroupId().value();
    var taken = group.name().value();
    assertThrows(
        GroupFacade.NameTakenRuntimeException.class,
        () ->
            facade.createWithMembers(
                new GroupFacade.NewGroup(taken, "digIT", null, null, parent), List.of()));
    var other =
        facade.createWithMembers(
            new GroupFacade.NewGroup("other-26", "Other", null, null, parent), List.of());
    int version = groups.get(new GroupId(other)).orElseThrow().version();
    assertThrows(
        GroupFacade.NameTakenRuntimeException.class,
        () ->
            facade.updateWithMembers(
                new GroupFacade.UpdateGroup(other, version, taken, "Other", null, null, parent),
                List.of()));
    assertEquals(2, db.queryForObject("SELECT count(*) FROM g_group", Integer.class));
    assertEquals("other-26", groups.get(new GroupId(other)).orElseThrow().name().value());
    assertEquals(group, reload());
  }

  @Test
  void theNamesAreChangedTogether() {
    var version =
        facade.changeUnofficialPostNames(
            group.id().value(),
            user.value(),
            List.of(change(post, "Chairman", "Big boss"), change(second, "", "Treasurer")));
    var after = reload();
    assertEquals(group.version() + 1, version.orElseThrow());
    assertEquals(version.getAsInt(), after.version());
    assertEquals(
        Set.of(
            new GroupMember(user, post.id(), new UnofficialPostName("Big boss")),
            new GroupMember(user, second.id(), new UnofficialPostName("Treasurer")),
            member(hidden, post)),
        Set.copyOf(after.groupMembers()));
    facade.changeUnofficialPostNames(
        group.id().value(), user.value(), List.of(change(second, "Treasurer", null)));
    assertTrue(reload().groupMembers().contains(member(user, second)));
  }

  @Test
  void aNameChangedMeanwhileRollsBackEveryName() {
    assertUnchanged(StaleDomainObjectException.class, change(second, "Outdated", "Treasurer"));
  }

  @Test
  void aPostNoLongerHeldRollsBackEveryName() {
    assertUnchanged(
        GroupFacade.PostNotFoundRuntimeException.class, change(addPost(3), "", "Treasurer"));
  }

  @Test
  void anInvalidNameChangesNothing() {
    assertUnchanged(IllegalArgumentException.class, change(second, "", "x".repeat(51)));
  }

  @Test
  void onlyYourOwnPostsCanBeNamed() {
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            facade.changeUnofficialPostNames(
                group.id().value(), hidden.value(), List.of(change(post, "", "Big boss"))));
    assertEquals(group, reload());
  }

  private void assertUnchanged(
      Class<? extends RuntimeException> error, UnofficialPostNameChange secondChange) {
    var changes = List.of(change(post, "Chairman", "Big boss"), secondChange);
    assertThrows(
        error, () -> facade.changeUnofficialPostNames(group.id().value(), user.value(), changes));
    assertEquals(group, reload());
  }

  private static UnofficialPostNameChange change(Post post, String from, String to) {
    return new UnofficialPostNameChange(post.id().value(), from, to);
  }
}
