package it.chalmers.gamma.app.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.authentication.Actor;
import it.chalmers.gamma.app.common.Email;
import it.chalmers.gamma.app.mail.domain.MailService;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.domain.*;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.ArrayList;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import java.util.Optional;
import java.util.function.Function;
import org.junit.jupiter.api.Test;

class EmailSignInCodesTest {

  @Test
  void masksAllButTheFirstAndLastCharacterWithAFixedNumberOfStars() {
    assertEquals("t***r@chalmers.it", EmailSignInCodes.mask("theodor@chalmers.it"));
    assertEquals("a***c@student.chalmers.se", EmailSignInCodes.mask("abc@student.chalmers.se"));
    assertEquals(
        EmailSignInCodes.mask("ab_cd@x.se").length(),
        EmailSignInCodes.mask("a_very_long_d@x.se").length());
  }

  @Test
  void shortLocalPartsShowOnlyTheFirstCharacter() {
    assertEquals("a***@x.se", EmailSignInCodes.mask("a@x.se"));
    assertEquals("a***@x.se", EmailSignInCodes.mask("ab@x.se"));
  }

  @Test
  void somethingThatIsNotAnEmailIsHiddenCompletely() {
    assertEquals("***", EmailSignInCodes.mask("no-at-sign"));
    assertEquals("***", EmailSignInCodes.mask("@x.se"));
  }

  @Test
  void codesMatchOnlyTheSameDigitsAndIgnoreSpaces() {
    SentCode sent = new SentCode("123456", Instant.now());
    assertTrue(sent.matches("123456"));
    assertTrue(sent.matches("123 456"));
    assertFalse(sent.matches("123457"));
    assertFalse(sent.matches("12345"));
    assertFalse(sent.matches(""));
    assertFalse(sent.matches(null));
  }

  @Test
  void codesExpireAndCanBeResentAfterAWhile() {
    Instant sentAt = Instant.parse("2026-01-01T00:00:00Z");
    SentCode sent = new SentCode("123456", sentAt);

    assertFalse(sent.isExpired(sentAt.plus(EmailSignInCodes.VALIDITY).minusMillis(1)));
    assertTrue(sent.isExpired(sentAt.plus(EmailSignInCodes.VALIDITY)));

    assertFalse(sent.canResend(sentAt.plusSeconds(1)));
    assertTrue(sent.canResend(sentAt.plus(EmailSignInCodes.RESEND_AFTER)));
  }

  @Test
  void aSecondRequestForTheSameSignInGetsTheCodeAlreadyMailedWithoutAnotherMail() {
    UserId id = UserId.generate();
    GammaUser user =
        new GammaUser(
            id,
            new Cid("alice"),
            new Nick("alice"),
            new FirstName("Test"),
            new LastName("Person"),
            new AcceptanceYear(2020),
            Language.EN,
            new UserExtended(new Email("alice@example.org"), 0, false, null));
    List<String> mailed = new ArrayList<>();
    Map<String, Long> counts = new HashMap<>();
    Map<String, SentCode> issued = new HashMap<>();
    EmailSignInCodes codes =
        new EmailSignInCodes(
            new ThrottlingService(null) {
              @Override
              public long count(String key) {
                return counts.merge(key, 1L, Long::sum);
              }

              @Override
              public void uncount(String key) {
                counts.merge(key, -1L, Long::sum);
              }
            },
            () -> (Actor.SigningIn) () -> user,
            stub(MailService.class, args -> mailed.add((String) args[3])),
            (scope, candidate) -> issued.computeIfAbsent(scope, ignored -> candidate));

    var other = UserId.generate();
    assertTrue(codes.send(other, "session").isEmpty());
    assertTrue(codes.maskedEmail(other).isEmpty());
    assertEquals(Optional.of("a***e@example.org"), codes.maskedEmail(id));
    assertTrue(counts.isEmpty());
    assertTrue(mailed.isEmpty());
    SentCode first = codes.send(id, "session").orElseThrow();
    SentCode overtaken = codes.send(id, "session").orElseThrow();
    SentCode elsewhere = codes.send(id, "other session").orElseThrow();

    assertEquals(first, overtaken);
    assertEquals(2, mailed.size());
    assertTrue(mailed.getFirst().contains(first.code()));
    assertTrue(mailed.getLast().contains(elsewhere.code()));
    assertEquals(List.of(2L), List.copyOf(counts.values()));
    assertEquals(2, issued.size());
  }

  @SuppressWarnings("unchecked")
  private static <T> T stub(Class<T> type, Function<Object[], Object> answer) {
    return (T)
        Proxy.newProxyInstance(
            type.getClassLoader(),
            new Class<?>[] {type},
            (proxy, method, args) -> {
              Object result = answer.apply(args);
              return method.getReturnType() == void.class ? null : result;
            });
  }

  @Test
  void theCodeIsNotPartOfItsDescription() {
    assertFalse(new SentCode("123456", Instant.now()).toString().contains("123456"));
  }
}
