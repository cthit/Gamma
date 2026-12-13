package it.chalmers.gamma.adapter.secondary.jdbc.oauth2;

import static it.chalmers.gamma.adapter.secondary.jdbc.Benchmark.measure;
import static java.util.concurrent.CompletableFuture.*;
import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.client.domain.ClientUid;
import it.chalmers.gamma.app.user.domain.UserId;
import java.time.Duration;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.concurrent.Executors;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Tag;
import org.junit.jupiter.api.Test;
import org.springframework.core.io.ClassPathResource;
import org.springframework.jdbc.datasource.init.ResourceDatabasePopulator;
import org.springframework.security.oauth2.server.authorization.OAuth2TokenType;

class AuthorizationScaleTest extends AuthorizationFixture {
  private record Student(UserId id, String email) {}

  private record Grant(UserId owner, ClientUid app, String token) {}

  private List<Grant> grants;

  @BeforeEach
  void issueGrants() {
    grants = populate();
    assertEquals(10000, grants.size());
  }

  @Test
  void aTokenLookupIsOneIndexedQueryAmongTenThousandGrants() {
    var first = grants.getFirst();
    transactions.executeWithoutResult(status -> {
      assertEquals(
          first.owner().value().toString(),
          withinQueries(1, () -> store.findByToken(first.token(), OAuth2TokenType.ACCESS_TOKEN))
              .orElseThrow()
              .getPrincipalName());
      db.execute("SELECT pg_stat_force_next_flush()");
    });
    assertTrue(
        db.queryForObject(
            "SELECT idx_scan > 0 FROM pg_stat_user_indexes WHERE indexrelname='g_oauth_authorization_tokens'",
            Boolean.class),
        "A token lookup must use the token index at this scale");
    store.revokeApproval(first.owner(), first.app());
    assertTrue(store.findByToken(first.token(), null).isEmpty());
    read(grants.get(9800));
  }

  @Test
  @Tag("benchmark")
  void measureTokenReadsAndRevocations() {
    measure("token", i -> read(grants.get(i * 193)));
    measure("revoke", i -> revoke(grants.get(i)));
    try (var pool = Executors.newFixedThreadPool(4)) {
      measure(
          "three token reads and one concurrent revocation",
          i ->
              allOf(
                      runAsync(() -> read(grants.get(1000 + i)), pool),
                      runAsync(() -> read(grants.get(4000 + i)), pool),
                      runAsync(() -> read(grants.get(7000 + i)), pool),
                      runAsync(() -> revoke(grants.get(100 + i)), pool))
                  .join());
    }
    assertTrue(store.findByToken(grants.getFirst().token(), null).isEmpty());
    assertTrue(store.findByToken(grants.get(100).token(), null).isEmpty());
    read(grants.get(9800));
  }

  private void read(Grant grant) {
    var found = store.findByToken(grant.token(), OAuth2TokenType.ACCESS_TOKEN).orElseThrow();
    assertEquals(grant.owner().value().toString(), found.getPrincipalName());
    assertEquals(grant.app().getValue(), found.getRegisteredClientId());
  }

  private void revoke(Grant grant) {
    store.revokeApproval(grant.owner(), grant.app());
  }

  private List<Grant> populate() {
    new ResourceDatabasePopulator(new ClassPathResource("fixtures/students.sql"))
        .execute(db.getDataSource());
    var students =
        db.query(
            "SELECT user_id,email FROM g_user WHERE cid LIKE 's%' AND NOT locked ORDER BY cid",
            (row, n) -> new Student(new UserId(row.getObject(1, UUID.class)), row.getString(2)));
    var clients = new ArrayList<ClientUid>();
    for (int i = 0; i < 8; i++) clients.add(client("Client " + i, null));
    var grants = new ArrayList<Grant>();
    transactions.executeWithoutResult(status -> {
      for (int i = 0; i < students.size(); i++)
        grants.add(issueTo(students.get(i), clients.get(i % clients.size())));
      for (int i = 0; i < 200; i++) grants.add(issueTo(students.get(i), client));
    });
    db.execute("VACUUM ANALYZE g_oauth_authorization");
    return grants;
  }

  private Grant issueTo(Student student, ClientUid app) {
    var grant = oidc(student.id(), app, student.email());
    assertTrue(store.importLegacy(grant, Duration.ofMinutes(30)));
    return new Grant(student.id(), app, grant.getAccessToken().getToken().getTokenValue());
  }
}
