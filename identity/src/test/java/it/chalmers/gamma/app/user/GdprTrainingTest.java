package it.chalmers.gamma.app.user;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertNotEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.adapter.secondary.jdbc.IdentityFixture;
import it.chalmers.gamma.adapter.secondary.jdbc.user.gdpr.GdprTrainedRepositoryAdapter;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.List;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class GdprTrainingTest extends IdentityFixture {

  @Override
  protected void configure() {
    super.configure();
    context.register(GdprTrainedRepositoryAdapter.class, UserGdprTrainingFacade.class);
  }

  @Test
  void aChangeAmongThousandsOfTrainedPeopleSendsAndWritesOnlyWhatChanged() {
    var training = context.getBean(UserGdprTrainingFacade.class);
    db.update(
        """
        INSERT INTO g_user(user_id,cid,nick,first_name,last_name,email,language,acceptance_year,version,locked,created_at,updated_at)
        SELECT gen_random_uuid(),'m'||n,'m'||n,'Test','Person','m'||n||'@example.org','EN',2020,1,false,now(),now()
        FROM generate_series(1,6000) n
        """);
    db.update(
        """
        INSERT INTO g_gdpr_trained(user_id,created_at)
        SELECT user_id,now() FROM g_user WHERE cid LIKE 'm%' ORDER BY cid LIMIT 5000
        """);
    UUID trained = db.queryForObject("SELECT user_id FROM g_gdpr_trained LIMIT 1", UUID.class);
    UUID untrained =
        db.queryForObject(
            """
            SELECT user_id FROM g_user u
            WHERE cid LIKE 'm%' AND NOT EXISTS (SELECT 1 FROM g_gdpr_trained t WHERE t.user_id=u.user_id)
            LIMIT 1
            """,
            UUID.class);
    signIn(admin);
    var loaded = training.getGdprTrained();
    assertEquals(5000, loaded.users().size());

    String saved =
        withinQueries(
            4,
            () ->
                training.changeGdprTrained(
                    loaded.revision(), List.of(untrained), List.of(trained)));

    var after = training.getGdprTrained();
    assertEquals(saved, after.revision());
    assertNotEquals(loaded.revision(), saved);
    assertEquals(5000, after.users().size());
    assertTrue(after.users().contains(untrained));
    assertFalse(after.users().contains(trained));
    assertThrows(
        StaleDomainObjectException.class,
        () -> training.changeGdprTrained(loaded.revision(), List.of(trained), List.of()));
    assertEquals(after, training.getGdprTrained());
    signIn(new UserId(untrained));
    assertThrows(
        it.chalmers.gamma.app.authentication.AccessGuard.AccessDeniedException.class,
        () -> training.changeGdprTrained(saved, List.of(trained), List.of()));
  }

  @Test
  void aChangeThatTrainsAnAccountRemovedMeanwhileIsRefusedWhole() {
    var training = context.getBean(UserGdprTrainingFacade.class);
    UUID removed = UUID.randomUUID();
    signIn(admin);
    training.changeGdprTrained(
        training.getGdprTrained().revision(), List.of(admin.value()), List.of());
    var loaded = training.getGdprTrained();

    assertThrows(
        StaleDomainObjectException.class,
        () ->
            training.changeGdprTrained(
                loaded.revision(), List.of(user.value(), removed), List.of(admin.value())));
    assertEquals(loaded, training.getGdprTrained());
    assertThrows(
        StaleDomainObjectException.class,
        () -> training.setGdprTrained(loaded.users(), List.of(user.value(), removed)));
    assertEquals(loaded, training.getGdprTrained());

    training.changeGdprTrained(loaded.revision(), List.of(user.value()), List.of(admin.value()));
    assertEquals(java.util.Set.of(user.value()), training.getGdprTrained().users());
  }
}
