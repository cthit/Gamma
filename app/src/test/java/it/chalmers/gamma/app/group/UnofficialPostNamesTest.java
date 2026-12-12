package it.chalmers.gamma.app.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.group.domain.GroupId;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.UUID;
import java.util.function.Supplier;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.BeforeEach;
import org.junit.jupiter.api.Test;
import org.springframework.context.annotation.AnnotationConfigApplicationContext;
import org.springframework.context.annotation.Bean;
import org.springframework.context.annotation.Configuration;
import org.springframework.security.authentication.UsernamePasswordAuthenticationToken;
import org.springframework.security.core.context.SecurityContextHolder;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.annotation.EnableTransactionManagement;
import org.springframework.transaction.support.AbstractPlatformTransactionManager;
import org.springframework.transaction.support.DefaultTransactionStatus;
import org.springframework.transaction.support.TransactionSynchronizationManager;

/**
 * A member's unofficial post names are changed all or nothing, in one transaction: a name that
 * someone else changed meanwhile, or a post the member no longer holds, rolls back the names
 * changed before it as well.
 */
class UnofficialPostNamesTest {

  private static final List<String> EVENTS = new ArrayList<>();
  private static final UUID ME = UUID.randomUUID();
  private static final UUID GROUP = UUID.randomUUID();
  private static final UUID CHAIRMAN = UUID.randomUUID();
  private static final UUID TREASURER = UUID.randomUUID();

  /** What the repository does when it is asked to change the names. */
  private static Supplier<RuntimeException> failure = () -> null;

  private static final List<Object> CHANGED = new ArrayList<>();

  private AnnotationConfigApplicationContext context;

  @BeforeEach
  void start() {
    EVENTS.clear();
    CHANGED.clear();
    failure = () -> null;
    this.context = new AnnotationConfigApplicationContext(Config.class);
    SecurityContextHolder.getContext()
        .setAuthentication(
            UsernamePasswordAuthenticationToken.authenticated(
                new UserAuthentication(
                    new GammaUser(
                        new UserId(ME),
                        new Cid("jhalpert"),
                        new Nick("Big Tuna"),
                        new FirstName("Jim"),
                        new LastName("Halpert"),
                        new AcceptanceYear(2020),
                        null,
                        null),
                    false),
                null,
                List.of()));
  }

  @AfterEach
  void stop() {
    SecurityContextHolder.clearContext();
    this.context.close();
  }

  @Test
  void theNamesAreChangedTogether() {
    names()
        .changeUnofficialPostNames(
            GROUP,
            ME,
            List.of(
                new GroupFacade.UnofficialPostNameChange(CHAIRMAN, "Chairman", "Big boss"),
                new GroupFacade.UnofficialPostNameChange(TREASURER, "", null)));

    assertEquals(List.of("begin", "change in transaction", "commit"), EVENTS);
    assertEquals(
        List.of(
            new GroupId(GROUP),
            new UserId(ME),
            List.of(
                new GroupRepository.UnofficialPostNameChange(
                    new PostId(CHAIRMAN), "Chairman", new UnofficialPostName("Big boss")),
                new GroupRepository.UnofficialPostNameChange(
                    new PostId(TREASURER), "", UnofficialPostName.none()))),
        CHANGED);
  }

  @Test
  void aNameChangedMeanwhileRollsBackEveryName() {
    failure = StaleDomainObjectException::new;

    assertThrows(StaleDomainObjectException.class, () -> changeBoth(names()));

    assertEquals(List.of("begin", "change in transaction", "rollback"), EVENTS);
  }

  @Test
  void aPostNoLongerHeldRollsBackEveryName() {
    failure = GroupRepository.PostNotFoundRuntimeException::new;

    assertThrows(GroupFacade.PostNotFoundRuntimeException.class, () -> changeBoth(names()));

    assertEquals(List.of("begin", "change in transaction", "rollback"), EVENTS);
  }

  @Test
  void anInvalidNameChangesNothing() {
    assertThrows(
        IllegalArgumentException.class,
        () ->
            names()
                .changeUnofficialPostNames(
                    GROUP,
                    ME,
                    List.of(
                        new GroupFacade.UnofficialPostNameChange(CHAIRMAN, "", "Big boss"),
                        new GroupFacade.UnofficialPostNameChange(TREASURER, "", "x".repeat(51)))));

    assertEquals(List.of("begin", "rollback"), EVENTS);
    assertEquals(List.of(), CHANGED);
  }

  @Test
  void onlyYourOwnPostsCanBeNamed() {
    assertThrows(
        AccessGuard.AccessDeniedException.class,
        () ->
            names()
                .changeUnofficialPostNames(
                    GROUP,
                    UUID.randomUUID(),
                    List.of(new GroupFacade.UnofficialPostNameChange(CHAIRMAN, "", "Big boss"))));

    assertEquals(List.of(), CHANGED);
  }

  private GroupFacade names() {
    return this.context.getBean(GroupFacade.class);
  }

  private static void changeBoth(GroupFacade names) {
    names.changeUnofficialPostNames(
        GROUP,
        ME,
        List.of(
            new GroupFacade.UnofficialPostNameChange(CHAIRMAN, "Chairman", "Big boss"),
            new GroupFacade.UnofficialPostNameChange(TREASURER, "", "Money man")));
  }

  @Configuration
  @EnableTransactionManagement
  static class Config {

    @Bean
    PlatformTransactionManager transactionManager() {
      return new AbstractPlatformTransactionManager() {
        @Override
        protected Object doGetTransaction() {
          return new Object();
        }

        @Override
        protected void doBegin(Object transaction, TransactionDefinition definition) {
          EVENTS.add("begin");
        }

        @Override
        protected void doCommit(DefaultTransactionStatus status) {
          EVENTS.add("commit");
        }

        @Override
        protected void doRollback(DefaultTransactionStatus status) {
          EVENTS.add("rollback");
        }
      };
    }

    @Bean
    GroupFacade groupFacade() {
      GroupRepository groups =
          (GroupRepository)
              Proxy.newProxyInstance(
                  GroupRepository.class.getClassLoader(),
                  new Class<?>[] {GroupRepository.class},
                  (proxy, method, args) -> {
                    if (!method.getName().equals("changeUnofficialPostNames")) {
                      throw new AssertionError(method.getName());
                    }
                    EVENTS.add(
                        TransactionSynchronizationManager.isActualTransactionActive()
                            ? "change in transaction"
                            : "change");
                    CHANGED.addAll(List.of(args));
                    RuntimeException failed = failure.get();
                    if (failed != null) {
                      throw failed;
                    }
                    return null;
                  });
      return new GroupFacade(
          new AccessGuard(new AuthenticationExtractor(), null), groups, null, null, null);
    }
  }
}
