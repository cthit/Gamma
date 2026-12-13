package it.chalmers.gamma.app.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.ClientOwnership;
import it.chalmers.gamma.app.authentication.TestActor;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName;
import it.chalmers.gamma.app.client.domain.authority.AuthoritySuperGroupPost;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.directory.DirectoryReferences;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;

class ClientAuthorityFacadeTest {
  private final TestActor actors = new TestActor();

  private final UUID clientUid = UUID.randomUUID();
  private final GammaUser me = user(UUID.randomUUID(), "me");
  private final GammaUser pam = user(UUID.randomUUID(), "pam");
  private final GammaUser dwight = user(UUID.randomUUID(), "dwight");
  private final List<Authority> saved = new ArrayList<>();
  private final List<String> calls = new ArrayList<>();
  private final Map<String, Answer> answers = new HashMap<>();

  @BeforeEach
  void signInAsAdmin() {
    actors.signIn(this.me, true);
    this.answers.put("lockChanges", args -> null);
    this.answers.put("get", args -> Optional.of(authority(List.of(this.pam))));
    this.answers.put("superGroups", args -> Map.of());
    this.answers.put("posts", args -> Map.of());
    this.answers.put(
        "publicProfiles",
        args -> Map.of(pam.id(), new PublicProfile(pam), dwight.id(), new PublicProfile(dwight)));
    this.answers.put(
        "save",
        args -> {
          saved.add((Authority) args[0]);
          return null;
        });
  }

  @Test
  void membersAreReplacedWhenNobodyChangedThemMeanwhile() throws Exception {
    facade()
        .setMembers(
            this.clientUid,
            "admin",
            members(this.pam.id().value(), this.pam.id().value()),
            members(this.pam.id().value(), this.dwight.id().value()));

    assertEquals(List.of(pam.id(), dwight.id()), saved.getFirst().users());
    assertEquals(List.of("lockChanges", "get"), this.calls.subList(0, 2));
  }

  @Test
  void membersThatSomeoneElseChangedMeanwhileAreLeftAsTheyAre() {
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            facade()
                .setMembers(this.clientUid, "admin", members(), members(this.dwight.id().value())));

    assertEquals(
        List.of("lockChanges", "get", "superGroups", "posts", "publicProfiles"), this.calls);
    assertEquals(List.of(), saved);
  }

  @Test
  void editingAnAuthorityPreservesAssignmentsHiddenFromTheEditor() throws Exception {
    answers.put("get", args -> Optional.of(authority(List.of(pam, dwight))));
    answers.put("publicProfiles", args -> Map.of(pam.id(), new PublicProfile(pam)));
    answers.put(
        "save",
        args -> {
          assertEquals(List.of(pam.id()), args[1]);
          saved.add((Authority) args[0]);
          return null;
        });
    facade().setMembers(clientUid, "admin", members(pam.id().value()), members());
    assertEquals(List.of(), saved.getFirst().users());
  }

  @Test
  void aNewAuthorityGetsItsMembersInOneTransaction() throws Exception {
    this.answers.put("create", args -> null);

    facade().create(this.clientUid, "admin", members(this.dwight.id().value()));

    assertEquals(List.of("create", "superGroups", "posts", "publicProfiles", "save"), this.calls);
    assertEquals(List.of(dwight.id()), saved.getFirst().users());
  }

  @Test
  void assignmentsToUnknownOrInvisibleReferencesCannotReplaceExistingMembers() {
    var unknown = UUID.randomUUID();
    var before = members(pam.id().value());
    var change = new ClientAuthorityFacade.AuthorityMembers(List.of(unknown), List.of(), List.of());
    assertThrows(
        ClientAuthorityFacade.SuperGroupNotFoundException.class,
        () -> facade().setMembers(clientUid, "admin", before, change));
    assertThrows(
        ClientAuthorityFacade.UserNotFoundException.class,
        () -> facade().setMembers(clientUid, "admin", before, members(unknown)));
    assertEquals(List.of(), saved);
  }

  @Test
  void descriptionsResolveSharedReferencesOnceAndPreserveDisplayOrder() {
    var parent = SuperGroupId.generate();
    var position = PostId.generate();
    var group = new SuperGroupSummary(parent.value(), 0, "digit", "digIT", "committee", "", "");
    var post = new PostSummary(position.value(), 0, "ordförande", "chair", "chair", 1);
    var first =
        authority(List.of(pam, dwight))
            .reassign(
                List.of(parent),
                List.of(new AuthoritySuperGroupPost(parent, position)),
                List.of(pam.id(), dwight.id()));
    var second =
        new Authority(
            first.client(),
            new AuthorityName("staff"),
            List.of(parent),
            List.of(),
            List.of(pam.id()));
    answers.put("getAllByClient", args -> List.of(first, second));
    answers.put("superGroups", args -> Map.of(parent, group));
    answers.put("posts", args -> Map.of(position, post));
    var result = facade().getAll(clientUid);
    assertEquals(List.of("getAllByClient", "superGroups", "posts", "publicProfiles"), calls);
    assertEquals(List.of(group), result.getLast().superGroups());
    assertEquals(
        List.of(new ClientAuthorityFacade.SuperGroupPostDTO(group, post)),
        result.getFirst().superGroupPosts());
    assertEquals(
        List.of(dwight.id().value(), pam.id().value()),
        result.getFirst().users().stream().map(PublicProfile::id).toList());
  }

  private ClientAuthorityFacade facade() {
    return new ClientAuthorityFacade(
        new AccessGuard(actors, fake(ClientOwnership.class)),
        fake(ClientAuthorityRepository.class),
        fake(PublicProfiles.class),
        fake(DirectoryReferences.class));
  }

  private static ClientAuthorityFacade.AuthorityMembers members(UUID... userIds) {
    return new ClientAuthorityFacade.AuthorityMembers(List.of(), List.of(), List.of(userIds));
  }

  private Authority authority(List<GammaUser> users) {
    return new Authority(
        new ClientUid(this.clientUid),
        new AuthorityName("admin"),
        List.of(),
        List.of(),
        users.stream().map(GammaUser::id).toList());
  }

  private static GammaUser user(UUID id, String nick) {
    return new GammaUser(
        new UserId(id),
        new Cid(nick + "cid"),
        new Nick(nick),
        new FirstName("Test"),
        new LastName("User"),
        new AcceptanceYear(2026),
        null,
        null);
  }

  private interface Answer {
    Object apply(Object[] args) throws Exception;
  }

  @SuppressWarnings("unchecked")
  private <T> T fake(Class<T> type) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
              if (method.getDeclaringClass() == Object.class) {
                return switch (method.getName()) {
                  case "hashCode" -> System.identityHashCode(proxy);
                  case "equals" -> proxy == args[0];
                  default -> type.getSimpleName();
                };
              }
              calls.add(method.getName());
              Answer answer = this.answers.get(method.getName());
              if (answer == null) {
                throw new AssertionError(
                    "Unexpected " + type.getSimpleName() + "." + method.getName());
              }
              return answer.apply(args);
            });
  }
}
