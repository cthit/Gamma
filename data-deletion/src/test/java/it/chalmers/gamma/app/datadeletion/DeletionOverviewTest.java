package it.chalmers.gamma.app.datadeletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.authentication.CurrentActor;
import it.chalmers.gamma.app.client.domain.*;
import it.chalmers.gamma.app.client.domain.approval.ClientApprovalsRepository;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.datadeletion.domain.DataDeletionRequestRepository;
import it.chalmers.gamma.app.user.domain.*;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

class DeletionOverviewTest {
  private record Member(GammaUser gammaUser, boolean isAdmin) implements Actor.SignedIn {}

  private final GammaUser me =
      new GammaUser(
          UserId.generate(),
          new Cid("jhalpert"),
          new Nick("Jim"),
          new FirstName("Jim"),
          new LastName("Halpert"),
          new AcceptanceYear(2020),
          Language.EN,
          null);

  @Test
  void partialSignInCannotReadContacts() {
    var overview = new DeletionOverview(guard((Actor.SigningIn) () -> me), null, null, null, null);
    assertThrows(AccessGuard.AccessDeniedException.class, overview::forCurrentUser);
  }

  @Test
  void groupsCurrentAndWithdrawnClientsByOwnerAndFallsBackToEmail() {
    var owner = new ClientUserOwner(me.id());
    Client current = client("Zoo", owner);
    Client withdrawn = client("alpha", owner);
    Client missingEmail = client("Unavailable", new ClientUserOwner(UserId.generate()));
    Client missingProfile = client("Archived", new ClientUserOwner(UserId.generate()));
    Client official = client("Official", new ClientOwnerOfficial());
    var emails =
        Map.of(
            current.clientUid(), new Email("jim@example.com"),
            withdrawn.clientUid(), new Email("jim@example.com"),
            missingProfile.clientUid(), new Email("archived@example.com"));
    var approvals =
        stub(
            ClientApprovalsRepository.class,
            (method, id) ->
                switch (method) {
                  case "getClientsByUserApproved" -> List.of(current, official, missingEmail);
                  case "getWithdrawnContacts" -> List.of(current, withdrawn, missingProfile);
                  default -> throw new AssertionError(method);
                });
    var clients =
        stub(
            ClientRepository.class,
            (method, id) ->
                switch (method) {
                  case "getAllUserClients" -> List.of(current, withdrawn);
                  case "getUserOwnerEmail" -> Optional.ofNullable(emails.get(id));
                  default -> throw new AssertionError(method);
                });
    var users =
        stub(
            UserRepository.class,
            (method, id) -> {
              assertEquals("get", method);
              return id.equals(me.id()) ? Optional.of(me) : Optional.empty();
            });
    var requests =
        stub(
            DataDeletionRequestRepository.class,
            (method, id) -> {
              assertEquals(me.id(), id);
              return switch (method) {
                case "getOpenFor" -> List.of();
                case "hasClearedFor" -> true;
                default -> throw new AssertionError(method);
              };
            });
    var overview =
        new DeletionOverview(guard(new Member(me, false)), users, clients, approvals, requests);

    assertEquals(
        new DeletionOverview.Overview(
            me.id().value(),
            "jhalpert",
            "Jim",
            List.of("Official"),
            true,
            List.of(
                new DeletionOverview.ClientOwner(
                    "archived@example.com", null, "archived@example.com", List.of("Archived")),
                new DeletionOverview.ClientOwner(
                    "Jim 'Jim' Halpert", "Jim", "jim@example.com", List.of("alpha", "Zoo"))),
            List.of("alpha", "Zoo")),
        overview.forCurrentUser());
  }

  private static AccessGuard guard(Actor actor) {
    return new AccessGuard(stub(CurrentActor.class, (method, id) -> actor), null);
  }

  private static Client client(String name, ClientOwner owner) {
    return new Client(
        ClientUid.generate(),
        ClientId.generate(),
        new ClientSecret("{bcrypt}test"),
        new ClientRedirectUrl("https://example.com"),
        new PrettyName(name),
        new Text(),
        List.of(),
        null,
        owner,
        null);
  }

  private static <T> T stub(Class<T> type, BiFunction<String, Object, Object> answer) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) ->
                answer.apply(method.getName(), args == null ? null : args[0])));
  }
}
