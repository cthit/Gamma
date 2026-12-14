package it.chalmers.gamma;

import org.springframework.boot.task.ThreadPoolTaskSchedulerBuilder;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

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
