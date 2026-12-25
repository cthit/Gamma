package it.chalmers.gamma.deletion;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.Actor;
import it.chalmers.gamma.access.CurrentActor;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.deletion.DeletionClients.Owner;
import it.chalmers.gamma.deletion.DeletionClients.Shared;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.PublicProfile;
import it.chalmers.gamma.platform.Email;
import java.lang.reflect.Proxy;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.BiFunction;
import org.junit.jupiter.api.Test;

class DeletionOverviewTest {
  private record Member(UserId userId, boolean isAdmin) implements Actor.SignedIn {}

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
    var overview = new DeletionOverview(guard((Actor.SigningIn) me::id), null, null, null);
    assertThrows(AccessGuard.AccessDeniedException.class, overview::forCurrentUser);
  }

  @Test
  void groupsCurrentAndWithdrawnClientsByOwnerAndFallsBackToEmail() {
    var owner = new Owner(me.id(), new Email("jim@example.com"), "Jim", "Jim 'Jim' Halpert");
    var hidden =
        new Owner(
            UserId.generate(), new Email("archived@example.com"), null, "archived@example.com");
    var clients =
        stub(
            DeletionClients.class,
            (method, id) -> {
              assertEquals(me.id(), id);
              return switch (method) {
                case "sharedWith" ->
                    List.of(
                        new Shared("Zoo", Optional.of(owner)),
                        new Shared("alpha", Optional.of(owner)),
                        new Shared("Archived", Optional.of(hidden)),
                        new Shared("Official", Optional.empty()));
                case "ownedBy" -> List.of("Zoo", "alpha");
                default -> throw new AssertionError(method);
              };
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
        new DeletionOverview(
            guard(new Member(me.id(), false)),
            clients,
            requests,
            ids -> Map.of(me.id(), new PublicProfile(me)));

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

  private static <T> T stub(Class<T> type, BiFunction<String, Object, Object> answer) {
    return type.cast(
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) ->
                answer.apply(method.getName(), args == null ? null : args[0])));
  }
}
