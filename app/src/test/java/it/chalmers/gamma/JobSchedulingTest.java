package it.chalmers.gamma;

import static org.junit.jupiter.api.Assertions.*;

import org.junit.jupiter.api.Test;
import org.springframework.boot.autoconfigure.task.TaskSchedulingAutoConfiguration;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Configuration;
import org.springframework.scheduling.annotation.EnableScheduling;
import org.springframework.scheduling.concurrent.SimpleAsyncTaskScheduler;
import org.springframework.scheduling.concurrent.ThreadPoolTaskScheduler;
import org.springframework.test.context.support.TestPropertySourceUtils;

class JobSchedulingTest {
  @Configuration(proxyBeanMethods = false)
  @EnableScheduling
  static class Scheduling {}

  @Test
  void preservesBootVirtualThreadsAndIsolatesSlowExternalJobs() {
    try (var context = schedulers(true)) {
      var jobs = context.getBean("taskScheduler");
      assertInstanceOf(SimpleAsyncTaskScheduler.class, jobs);
      var notifications = context.getBean("notificationScheduler");
      var images = context.getBean("imageScheduler");
      var sessions = context.getBean("sessionCleanupScheduler");
      assertNotSame(sessions, jobs);
      assertNotSame(sessions, notifications);
      assertNotSame(sessions, images);
      assertNotSame(jobs, notifications);
      assertNotSame(jobs, images);
      assertNotSame(notifications, images);
    }
  }

  @Test
  void honorsTheBootPoolSizeOnPlatformThreads() {
    try (var context = schedulers(false)) {
      var scheduler = context.getBean("taskScheduler", ThreadPoolTaskScheduler.class);
      assertEquals(4, scheduler.getScheduledThreadPoolExecutor().getCorePoolSize());
    }
  }

  private static AnnotationConfigApplicationContext schedulers(boolean virtual) {
    var context = new AnnotationConfigApplicationContext();
    TestPropertySourceUtils.addInlinedPropertiesToEnvironment(
        context, "spring.threads.virtual.enabled=" + virtual, "spring.task.scheduling.pool.size=4");
    context.register(Scheduling.class, JobScheduling.class, TaskSchedulingAutoConfiguration.class);
    context.refresh();
    return context;
  }
}
