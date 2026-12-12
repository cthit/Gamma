package it.chalmers.gamma.app.client;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.ClientOwnership;
import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.client.domain.authority.Authority;
import it.chalmers.gamma.app.client.domain.authority.AuthorityName;
import it.chalmers.gamma.app.client.domain.authority.ClientAuthorityRepository;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.post.domain.PostRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.user.PublicProfile;
import it.chalmers.gamma.app.user.PublicProfiles;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;

class ClientAuthorityFacadeTest {

  private final UUID clientUid = UUID.randomUUID();
  private final GammaUser me = user(UUID.randomUUID(), "me");
  private final GammaUser pam = user(UUID.randomUUID(), "pam");
  private final GammaUser dwight = user(UUID.randomUUID(), "dwight");
  private final List<String> calls = new ArrayList<>();
  private final Map<String, Answer> answers = new HashMap<>();

  @BeforeEach
  void signInAsAdmin() {
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(this.me, true), null, List.of()));
    this.answers.put("lockChanges", args -> null);
    this.answers.put("get", args -> Optional.of(authority(List.of(this.pam))));
    this.answers.put(
        "publicProfile",
        args ->
            Optional.of(new PublicProfile(args[0].equals(this.pam.id()) ? this.pam : this.dwight)));
    this.answers.put(
        "save",
        args -> {
          this.calls.add(
              "saved " + ((Authority) args[0]).users().stream().map(PublicProfile::nick).toList());
          return null;
        });
  }

  @AfterEach
  void clearAuthentication() {
    SecurityContextHolder.clearContext();
  }

  @Test
  void membersAreReplacedWhenNobodyChangedThemMeanwhile() throws Exception {
    facade()
        .setMembers(
            this.clientUid,
            "admin",
            members(this.pam.id().value(), this.pam.id().value()),
            members(this.pam.id().value(), this.dwight.id().value()));

    assertEquals("saved [pam, dwight]", this.calls.getLast());
    assertEquals(List.of("lockChanges", "get"), this.calls.subList(0, 2));
  }

  @Test
  void membersThatSomeoneElseChangedMeanwhileAreLeftAsTheyAre() {
    assertThrows(
        StaleDomainObjectException.class,
        () ->
            facade()
                .setMembers(this.clientUid, "admin", members(), members(this.dwight.id().value())));

    assertEquals(List.of("lockChanges", "get"), this.calls);
  }

  @Test
  void aNewAuthorityGetsItsMembersInOneTransaction() throws Exception {
    this.answers.put("create", args -> null);

    facade().create(this.clientUid, "admin", members(this.dwight.id().value()));

    assertEquals(List.of("create", "get", "publicProfile", "saved [dwight]"), this.calls);
  }

  private ClientAuthorityFacade facade() {
    return new ClientAuthorityFacade(
        new AccessGuard(new AuthenticationExtractor(), fake(ClientOwnership.class)),
        fake(ClientAuthorityRepository.class),
        fake(PublicProfiles.class),
        fake(SuperGroupRepository.class),
        fake(PostRepository.class));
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
        users.stream().map(PublicProfile::new).toList());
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
              if (!method.getName().equals("save")) {
                this.calls.add(method.getName());
              }
              Answer answer = this.answers.get(method.getName());
              if (answer == null) {
                throw new AssertionError(
                    "Unexpected " + type.getSimpleName() + "." + method.getName());
              }
              return answer.apply(args);
            });
  }
}
