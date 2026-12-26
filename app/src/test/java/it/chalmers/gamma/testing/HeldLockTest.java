package it.chalmers.gamma.testing;

import static org.assertj.core.api.Assertions.assertThat;
import static org.assertj.core.api.Assertions.assertThatThrownBy;

import org.junit.jupiter.api.Test;

class HeldLockTest extends GammaTest {

  @Test
  void aWaiterOnAnotherAccountDoesNotCount() {
    var alice = given.member("alice");
    var bruno = given.member("bruno");

    try (var first = hold(alice);
        var second = hold(bruno)) {
      var waiting =
          first.next(
              () -> db.update("UPDATE g_user SET nick='Alice' WHERE user_id=?", alice.uuid()));

      assertThatThrownBy(() -> second.next(() -> "immediate"))
          .isInstanceOf(AssertionError.class)
          .hasMessageContaining("did not wait");

      first.commit();
      assertThat(waiting.answer()).isOne();
    }
  }

  @Test
  void aFailureWhileSettingUpTheLockReleasesIt() {
    var failure = new AssertionError("Setup failed");

    assertThatThrownBy(() ->
            hold(other -> {
              other.execute("SELECT pg_advisory_xact_lock(42)");
              throw failure;
            }))
        .isSameAs(failure);
    assertThat(db.queryForObject("SELECT pg_try_advisory_xact_lock(42)", Boolean.class)).isTrue();
  }
}
