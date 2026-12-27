package it.chalmers.gamma.platform.db;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import it.chalmers.gamma.testing.GammaTest;
import org.junit.jupiter.api.Test;
import org.springframework.beans.factory.annotation.Autowired;
import org.springframework.transaction.support.TransactionOperations;

class DbTest extends GammaTest {
  @Autowired private TransactionOperations transactions;

  @Test
  void advisoryLocksNeedAnEnclosingTransaction() {
    var database = new Db(db);

    assertThatThrownBy(() -> database.lock(Lock.ADMINS)).isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> database.lockShared(Lock.CLIENT_CASCADES))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> database.lock(Lock.MAIL, "challenge"))
        .isInstanceOf(IllegalStateException.class);
  }

  @Test
  void aTransactionMayRepeatALockButMustTakeNewLocksInOrder() {
    var database = new Db(db);

    transactions.executeWithoutResult(transaction -> {
      database.lock(Lock.ADMINS);
      database.lock(Lock.GDPR_TRAINED);
      database.lockShared(Lock.CLIENT_CASCADES);
      database.lock(Lock.SUPER_GROUPS);
      database.lock(Lock.POSTS);
      database.lock(Lock.MAIL, "challenge");
      database.lock(Lock.ADMINS);
    });

    assertThatThrownBy(() ->
            transactions.executeWithoutResult(transaction -> {
              database.lock(Lock.MAIL, "challenge");
              database.lock(Lock.ADMINS);
            }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining("ADMINS")
        .hasMessageContaining("MAIL");

    transactions.executeWithoutResult(transaction -> database.lock(Lock.ADMINS));
  }

  @Test
  void aSharedLockCannotBeUpgradedToExclusive() {
    var database = new Db(db);
    var lock = Lock.CLIENT_CASCADES;

    transactions.executeWithoutResult(transaction -> {
      database.lock(lock);
      database.lockShared(lock);
      database.lock(lock);
    });

    assertThatThrownBy(() ->
            transactions.executeWithoutResult(transaction -> {
              database.lockShared(lock);
              database.lockShared(lock);
              database.lock(lock);
            }))
        .isInstanceOf(IllegalStateException.class)
        .hasMessageContaining(lock.name());
  }

  @Test
  void primitiveColumnsDefaultToZeroOrFalseButNullableNumbersPreserveNull() {
    var database = new Db(db);
    record Values(int number, long big, boolean flag, Integer nullable) {}

    var values =
        database.get(
            "SELECT NULL::int AS i, NULL::bigint AS n, NULL::boolean AS flag",
            row ->
                new Values(row.number("i"), row.big("n"), row.is("flag"), row.numberOrNull("i")));

    assertThat(values).isEqualTo(new Values(0, 0, false, null));
  }

  @Test
  void findAllowsAMissingRowAndGetRequiresExactlyOne() {
    var database = new Db(db);
    String missing = "SELECT 1 AS n WHERE false";
    String duplicate = "SELECT 1 AS n UNION ALL SELECT 2";

    assertThat(database.find(missing, row -> row.number("n"))).isEmpty();
    assertThatThrownBy(() -> database.get(missing, row -> row.number("n")))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> database.find(duplicate, row -> row.number("n")))
        .isInstanceOf(IllegalStateException.class);
    assertThatThrownBy(() -> database.get(duplicate, row -> row.number("n")))
        .isInstanceOf(IllegalStateException.class);
  }
}
