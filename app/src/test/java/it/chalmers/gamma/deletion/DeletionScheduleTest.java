package it.chalmers.gamma.deletion;

import static org.assertj.core.api.Assertions.assertThat;

import java.io.IOException;
import java.time.Clock;
import java.time.Instant;
import java.time.ZoneId;
import java.time.ZoneOffset;
import org.junit.jupiter.params.ParameterizedTest;
import org.junit.jupiter.params.provider.CsvSource;
import org.springframework.boot.env.YamlPropertySourceLoader;
import org.springframework.core.io.ClassPathResource;
import org.springframework.mock.env.MockEnvironment;
import org.springframework.scheduling.annotation.Scheduled;
import org.springframework.scheduling.support.CronTrigger;
import org.springframework.scheduling.support.SimpleTriggerContext;

/** By default the cleanup runs at three and the digest goes out at eight in Stockholm. */
class DeletionScheduleTest {

  @ParameterizedTest
  @CsvSource({"2026-01-15,02:00,07:00", "2026-07-15,01:00,06:00"})
  void cleanupAtThreeAndDigestAtEightFollowStockholmTime(String day, String cleanup, String digest)
      throws Exception {
    var midnight = Clock.fixed(Instant.parse(day + "T00:00:00Z"), ZoneOffset.UTC);

    assertThat(nextWithShippedDefaults(DeletionRequests.class, "removeOldCleared", midnight))
        .isEqualTo(Instant.parse(day + "T" + cleanup + ":00Z"));
    assertThat(nextWithShippedDefaults(DeletionMail.class, "send", midnight))
        .isEqualTo(Instant.parse(day + "T" + digest + ":00Z"));
  }

  private static Instant nextWithShippedDefaults(Class<?> job, String method, Clock clock)
      throws NoSuchMethodException, IOException {
    var scheduled = job.getMethod(method).getAnnotation(Scheduled.class);
    // Read the shipped defaults without any overrides from the developer's environment.
    var defaults = new MockEnvironment();
    new YamlPropertySourceLoader()
        .load("gamma", new ClassPathResource("application.yml"))
        .forEach(defaults.getPropertySources()::addLast);
    var cron = defaults.resolveRequiredPlaceholders(scheduled.cron());
    var zone = ZoneId.of(defaults.resolveRequiredPlaceholders(scheduled.zone()));
    return new CronTrigger(cron, zone).nextExecution(new SimpleTriggerContext(clock));
  }
}
