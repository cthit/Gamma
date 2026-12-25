package it.chalmers.gamma.registration;
import it.chalmers.gamma.signin.PasswordResetRepository;


import static org.junit.jupiter.api.Assertions.assertEquals;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.platform.ThrottlingService;
import it.chalmers.gamma.testing.AccountStub;
import it.chalmers.gamma.testing.TestActor;
import java.lang.reflect.Proxy;
import java.util.ArrayList;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.junit.jupiter.api.Test;

class PasswordResetThrottleTest {

  @Test
  void aThrottledRequestLeavesThePreviousLinkWorking() {
    UserId userId = new UserId(UUID.randomUUID());
    List<String> calls = new ArrayList<>();

    AccountStub users =
        stub(
            AccountStub.class,
            name ->
                switch (name) {
                  case "findId" -> Optional.of(userId);
                  case "isEmailRecoveryEnabled" -> true;
                  default -> throw new AssertionError(name);
                });
    PasswordResetRepository resets =
        stub(
            PasswordResetRepository.class,
            name -> {
              calls.add(name);
              throw new AssertionError("A new link replaced the previous one: " + name);
            });
    MailService mail =
        stub(
            MailService.class,
            name -> {
              throw new AssertionError("Mailed while throttled");
            });
    List<String> throttled = new ArrayList<>();
    ThrottlingService throttling =
        new ThrottlingService(null) {
          @Override
          public boolean canProceed(String key, int maxPerDay) {
            throttled.add(key);
            return false;
          }
        };

    new RequestPasswordReset(
            new AccessGuard(new TestActor(), null),
            users,
            users,
            resets,
            throttling,
            mail,
            org.springframework.transaction.support.TransactionOperations.withoutTransaction(),
            () -> true,
            "https://gamma.example.org")
        .request("tester");

    assertEquals(List.of(userId.value() + "-password-reset"), throttled);
    assertEquals(List.of(), calls);
  }

  private interface Handler {
    Object handle(String name);
  }

  @SuppressWarnings("unchecked")
  private static <T> T stub(Class<T> type, Handler handler) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> handler.handle(method.getName()));
  }
}
