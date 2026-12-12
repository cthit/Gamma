package it.chalmers.gamma.app.group;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.post.domain.PostRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.domain.AcceptanceYear;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.user.domain.FirstName;
import it.chalmers.gamma.app.user.domain.GammaUser;
import it.chalmers.gamma.app.user.domain.LastName;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.Nick;
import it.chalmers.gamma.app.user.domain.UserId;
import it.chalmers.gamma.app.user.domain.UserRepository;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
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
 * A group is changed together with its members, in one transaction: a member whose post no longer
 * exists rolls the change of the group back as well, rather than leaving half of it.
 */
class GroupChangesWithMembersTest {

  private static final List<String> EVENTS = new ArrayList<>();

  private AnnotationConfigApplicationContext context;

  @BeforeEach
  void start() {
    EVENTS.clear();
    this.context = new AnnotationConfigApplicationContext(Config.class);
    var token =
        UsernamePasswordAuthenticationToken.authenticated(
            UUID.randomUUID().toString(), null, List.of());
    token.setDetails(
        new UserAuthentication(
            new GammaUser(
                new UserId(UUID.randomUUID()),
                new Cid("admin"),
                new Nick("Admin"),
                new FirstName("Ad"),
                new LastName("Min"),
                new AcceptanceYear(2020),
                null,
                null),
            true));
    SecurityContextHolder.getContext().setAuthentication(token);
  }

  @AfterEach
  void stop() {
    SecurityContextHolder.clearContext();
    this.context.close();
  }

  @Test
  void aNewGroupWithAMemberWhosePostIsGoneIsNotCreated() {
    GroupFacade groups = this.context.getBean(GroupFacade.class);

    assertThrows(
        GroupFacade.PostNotFoundRuntimeException.class,
        () ->
            groups.createWithMembers(
                new GroupFacade.NewGroup("digit", "digIT", null, null, UUID.randomUUID()),
                List.of(new GroupFacade.ShallowMember(UUID.randomUUID(), UUID.randomUUID(), ""))));

    // The group was saved in the same transaction as the members, which was rolled back.
    assertEquals(List.of("begin", "save in transaction", "rollback"), EVENTS);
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
      List<Group> saved = new ArrayList<>();
      GroupRepository groups =
          proxy(
              GroupRepository.class,
              (name, args) ->
                  switch (name) {
                    case "save" -> {
                      EVENTS.add(
                          TransactionSynchronizationManager.isActualTransactionActive()
                              ? "save in transaction"
                              : "save");
                      saved.add((Group) args[0]);
                      yield null;
                    }
                    case "get" -> Optional.of(saved.getLast());
                    default -> throw new AssertionError(name);
                  });
      SuperGroupRepository superGroups =
          proxy(
              SuperGroupRepository.class,
              (name, args) ->
                  Optional.of(
                      new SuperGroup(
                          (SuperGroupId) args[0],
                          0,
                          new Name("digit"),
                          new PrettyName("digIT"),
                          new SuperGroupType("committee"),
                          new Text("", ""))));
      // Every post is gone.
      PostRepository posts = proxy(PostRepository.class, (name, args) -> Optional.empty());
      UserRepository users = proxy(UserRepository.class, (name, args) -> Optional.empty());
      return new GroupFacade(
          new AccessGuard(new AuthenticationExtractor(), null), groups, users, posts, superGroups);
    }
  }

  @FunctionalInterface
  private interface Handler {
    Object handle(String method, Object[] args);
  }

  @SuppressWarnings("unchecked")
  private static <T> T proxy(Class<T> type, Handler handler) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> handler.handle(method.getName(), args));
  }
}
