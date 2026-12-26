package it.chalmers.gamma;

import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

/**
 * Threads for the jobs that talk to something outside the database, so that a slow mail server,
 * Redis or disk does not hold up any other job.
 *
 * <p>A job is a method with {@code @Scheduled}, in the class whose data it is about or in one of
 * its own. It names one of these methods if it needs its threads. All others share the scheduler of
 * Spring Boot. Tests run a job through their class {@code Jobs}.
 */
@Configuration(proxyBeanMethods = false)
class JobScheduling {
  @Bean(defaultCandidate = false)
  ThreadPoolTaskScheduler sessionCleanupScheduler(ThreadPoolTaskSchedulerBuilder builder) {
    return builder.poolSize(1).threadNamePrefix("session-cleanup-").build();
  }

  @Bean(defaultCandidate = false)
  ThreadPoolTaskScheduler imageScheduler(ThreadPoolTaskSchedulerBuilder builder) {
    return builder.poolSize(2).threadNamePrefix("image-").build();
  }

  @Bean(defaultCandidate = false)
  ThreadPoolTaskScheduler notificationScheduler(ThreadPoolTaskSchedulerBuilder builder) {
    return builder.poolSize(1).threadNamePrefix("notification-").build();
  }
}
