package it.chalmers.gamma.adapter.secondary.mail;

import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;

@Configuration(proxyBeanMethods = false)
class DeliveryScheduling {
  @Bean
  ThreadPoolTaskScheduler taskScheduler() {
    return new ThreadPoolTaskScheduler();
  }

  @Bean
  ThreadPoolTaskScheduler notificationScheduler() {
    return new ThreadPoolTaskScheduler();
  }
}
