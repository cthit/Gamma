package it.chalmers.gamma.people;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.Actor;
import it.chalmers.gamma.access.CurrentActor;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.deletion.DataDeletionFacade;
import it.chalmers.gamma.deletion.DataDeletionRecipientRepositoryAdapter;
import it.chalmers.gamma.deletion.DataDeletionRequestRepositoryAdapter;
import it.chalmers.gamma.testing.PostgresTest;
import java.util.Set;
import org.junit.jupiter.api.Test;

class ClearedRequestProfilesTest extends PostgresTest {
  private record Administrator(UserId userId) implements Actor.SignedIn {
    public boolean isAdmin() {
      return true;
    }
  }

  @Override
  protected void configure() {
    var admin = new Administrator(seededAccount().id());
    context.registerBean(CurrentActor.class, () -> () -> admin);
    context.registerBean(
        AccessGuard.class, () -> new AccessGuard(context.getBean(CurrentActor.class), null));
    context.registerBean(
        ProfilePolicy.class,
        () -> new ProfilePolicy(context.getBean(CurrentActor.class), (users, client) -> Set.of()));
    context.register(
        JdbcProfileQueries.class,
        DataDeletionRequestRepositoryAdapter.class,
        DataDeletionRecipientRepositoryAdapter.class,
        DataDeletionFacade.class);
  }

  @Test
  void oneYearOfClearedRequestsUsesOneProfileQueryEvenWhenAdministratorsHaveLeft() {
    var audit = context.getBean(DataDeletionFacade.class);
    db.execute("TRUNCATE g_data_deletion_request");
    assertTrue(withinQueries(1, audit::getClearedRequests).isEmpty());
    db.update(
        """
        INSERT INTO g_data_deletion_request(data_deletion_request_id,user_id,client_uid,reason,created_at,cleared_at,cleared_by)
        SELECT gen_random_uuid(),gen_random_uuid(),gen_random_uuid(),'ACCOUNT_DELETED',
           now()-interval '1 year',now()-n*interval '1 day',CASE WHEN n%2=0 THEN ? ELSE ? END
        FROM generate_series(0,364) n
        """,
        user.value(), hidden.value());
    var result = withinQueries(2, audit::getClearedRequests);
    assertEquals(365, result.size());
    assertEquals("Test 'alice' Person", result.getFirst().clearedByName());
    assertEquals("Test 'bruno' Person", result.get(1).clearedByName());
    db.update("DELETE FROM g_user WHERE user_id=?", hidden.value());
    var afterDeparture = withinQueries(2, audit::getClearedRequests);
    assertEquals(365, afterDeparture.size());
    assertNull(afterDeparture.get(1).clearedBy());
    assertNull(afterDeparture.get(1).clearedByName());
    assertEquals(result.getLast(), afterDeparture.getLast());
  }
}
