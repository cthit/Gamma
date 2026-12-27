package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import it.chalmers.gamma.access.UserId;
import java.util.ArrayList;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.ValueSource;
import org.springframework.data.redis.RedisConnectionFailureException;

class SignInLimitsTest {
  @ParameterizedTest
  @ValueSource(ints = {1, 2, 3})
  void aFailedResetDoesNotPreventTheOthers(int failure) {
    var user = UserId.generate();
    var attempted = new ArrayList<String>();

    SignInLimits.resetEachCounter(
        user,
        counter -> {
          attempted.add(counter);
          if (attempted.size() == failure) throw new RedisConnectionFailureException("timeout");
        });

    assertThat(attempted)
        .containsExactlyInAnyOrder(
            "totp:" + user.value(),
            "sign-in-email-code:" + user.value(),
            "sign-in-email-mail:" + user.value());
  }
}
