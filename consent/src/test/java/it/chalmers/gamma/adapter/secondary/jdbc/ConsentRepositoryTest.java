package it.chalmers.gamma.adapter.secondary.jdbc;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.ClientApprovalsRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.JdbcApprovedClients;
import it.chalmers.gamma.adapter.secondary.jdbc.client.approvals.JdbcApprovedPeople;
import it.chalmers.gamma.app.consent.ApprovedClients;
import it.chalmers.gamma.app.user.DirectoryVisibility;
import it.chalmers.gamma.app.user.PublicProfile;
import java.util.*;
import org.junit.jupiter.api.*;

class ConsentRepositoryTest extends PostgresTest {
  @Test
  void approvalListsRespectTheClientAndOnlyAdministratorsCanIncludeLockedAccounts() {
    var people = new JdbcApprovedPeople(db);
    var grants = new ClientApprovalsRepositoryAdapter(db);
    var app = client("App", user);
    var other = client("Another", null);
    grants.addClientApproval(user, app);
    grants.addClientApproval(hidden, app);
    assertEquals(
        Set.of(user, hidden),
        withinQueries(1, () -> grants.approvedUsers(Set.of(user, hidden), app)));
    assertTrue(grants.approvedUsers(Set.of(user), other).isEmpty());
    assertTrue(grants.approvedUsers(Set.of(), app).isEmpty());
    assertEquals(
        List.of(user.value()),
        withinQueries(1, () -> people.forClient(app, DirectoryVisibility.PUBLIC)).stream()
            .map(PublicProfile::id)
            .toList());
    assertEquals(2, people.forClient(app, DirectoryVisibility.ADMINISTRATOR).size());
    assertTrue(people.forClient(other, DirectoryVisibility.ADMINISTRATOR).isEmpty());
    grants.deleteUserApproval(app, user);
    assertTrue(people.forClient(app, DirectoryVisibility.PUBLIC).isEmpty());
  }

  @Test
  void consentListsOnlyTheUsersGrantsAndUnresolvedContacts() {
    var grants = new ClientApprovalsRepositoryAdapter(db);
    var summaries = new JdbcApprovedClients(db);
    var shared = client("Shared", hidden);
    var official = client("Official", null);
    var unrelated = client("Unrelated", null);
    grants.addClientApproval(user, shared);
    grants.addClientApproval(user, official);
    grants.addClientApproval(hidden, unrelated);
    grants.rememberWithdrawnContact(user, official);
    grants.rememberWithdrawnContact(user, unrelated);
    assertTrue(summaries.withdrawn(user).isEmpty());
    assertEquals(
        List.of("Official", "Shared"),
        withinQueries(1, () -> summaries.current(user)).stream()
            .map(ApprovedClients.Summary::name)
            .sorted()
            .toList());

    grants.rememberWithdrawnContact(user, shared);
    grants.rememberWithdrawnContact(user, shared);
    grants.deleteUserApproval(shared, user);
    assertEquals(
        List.of(new ApprovedClients.Summary(shared.value(), "Shared", "Description")),
        withinQueries(1, () -> summaries.withdrawn(user)));
    assertEquals(1, summaries.current(user).size());
    grants.dismissWithdrawnContact(user, shared);
    assertTrue(summaries.withdrawn(user).isEmpty());
  }
}
