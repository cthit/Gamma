package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.datadeletion.JdbcDeletionClients;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.datadeletion.DeletionClients;
import it.chalmers.gamma.app.user.ProfileVisibility;
import java.util.*;
import org.junit.jupiter.api.*;

class DeletionClientsTest extends PostgresTest {

  private boolean admin = true;

  @Override
  protected void configure() {
    context.registerBean(
        ProfileVisibility.class,
        () ->
            (id, locked) -> {
              if (admin || id.equals(user)) return ProfileVisibility.Access.EXTENDED;
              return locked ? ProfileVisibility.Access.HIDDEN : ProfileVisibility.Access.PUBLIC;
            });
  }

  @Test
  void onlyApprovedAndWithdrawnContactsAreDisclosed() {
    var clients = new JdbcDeletionClients(db, context.getBean(ProfileVisibility.class));
    var shared = client("Shared", hidden);
    var official = client("Official", null);
    var unrelated = client("Unrelated", null);
    db.update(
        "INSERT INTO g_user_approval(user_id,client_uid,created_at) VALUES (?,?,now()),(?,?,now()),(?,?,now())",
        user.value(),
        shared.value(),
        user.value(),
        official.value(),
        hidden.value(),
        unrelated.value());
    var approved = new DeletionClients.Official(official, new PrettyName("Official"));
    assertEquals(List.of(approved), withinQueries(1, () -> clients.officialApprovals(user)));
    assertEquals(
        Optional.of(approved), withinQueries(1, () -> clients.officialApproval(user, official)));
    assertTrue(clients.officialApproval(user, shared).isEmpty());
    assertTrue(clients.officialApproval(user, unrelated).isEmpty());
    assertEquals(List.of("Shared"), withinQueries(1, () -> clients.ownedBy(hidden)));
    assertTrue(clients.ownedBy(user).isEmpty());

    db.update(
        "INSERT INTO g_withdrawn_client_contact(user_id,client_uid) VALUES (?,?)",
        user.value(),
        shared.value());
    assertEquals(2, withinQueries(1, () -> clients.sharedWith(user)).size());
    db.update(
        "DELETE FROM g_user_approval WHERE user_id=? AND client_uid=?",
        user.value(),
        shared.value());
    var owner =
        clients.sharedWith(user).stream()
            .flatMap(c -> c.owner().stream())
            .findFirst()
            .orElseThrow();
    assertEquals("Test 'bruno' Person", owner.name());
    admin = false;
    var contact =
        withinQueries(1, () -> clients.sharedWith(user)).stream()
            .flatMap(c -> c.owner().stream())
            .findFirst()
            .orElseThrow();
    assertNull(contact.firstName());
    assertEquals("bruno@example.org", contact.name());
    db.update("DELETE FROM g_withdrawn_client_contact WHERE user_id=?", user.value());
    assertEquals(
        List.of(new DeletionClients.Shared("Official", Optional.empty())),
        clients.sharedWith(user));
  }
}
