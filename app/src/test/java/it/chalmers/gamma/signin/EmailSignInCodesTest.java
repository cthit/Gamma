package it.chalmers.gamma.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.access.Actor;
import it.chalmers.gamma.access.UserId;
import it.chalmers.gamma.mail.MailPurpose.Challenge;
import it.chalmers.gamma.mail.MailService;
import it.chalmers.gamma.people.AcceptanceYear;
import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.people.FirstName;
import it.chalmers.gamma.people.GammaUser;
import it.chalmers.gamma.people.Language;
import it.chalmers.gamma.people.LastName;
import it.chalmers.gamma.people.Nick;
import it.chalmers.gamma.people.UserExtended;
import it.chalmers.gamma.platform.Email;
import it.chalmers.gamma.platform.ThrottlingService;
import it.chalmers.gamma.signin.EmailSignInCodes.MailedCode;
import it.chalmers.gamma.signin.EmailSignInCodes.SentCode;
import java.lang.reflect.Proxy;
import java.time.Instant;
import java.util.HashMap;
import java.util.LinkedHashMap;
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

  private final UserId id = UserId.generate();
  private final GammaUser user =
      new GammaUser(
          id,
          new Cid("alice"),
          new Nick("alice"),
          new FirstName("Test"),
          new LastName("Person"),
          new AcceptanceYear(2020),
          Language.EN,
          new UserExtended(new Email("alice@example.org"), 0, false, null));
  private final Map<Challenge, String> queued = new LinkedHashMap<>();
  private final Map<String, Long> counts = new HashMap<>();
  private final Map<String, SentCode> issued = new HashMap<>();

  private EmailSignInCodes codes(MailService mail) {
    return new EmailSignInCodes(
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
        () -> (Actor.SigningIn) () -> id,
        mail,
        (scope, candidate) -> issued.computeIfAbsent(scope, ignored -> candidate),
        account -> Optional.of(user));
  }

  private MailService queue() {
    return stub(
        MailService.class, args -> queued.putIfAbsent((Challenge) args[0], (String) args[3]));
  }

  @Test
  void aSecondRequestForTheSameSignInGetsTheCodeAlreadyMailedWithoutAnotherMail() {
    EmailSignInCodes codes = codes(queue());

    var other = UserId.generate();
    assertTrue(codes.send(other, "session").isEmpty());
    assertTrue(codes.maskedEmail(other).isEmpty());
    assertEquals(Optional.of("a***e@example.org"), codes.maskedEmail(id));
    assertTrue(counts.isEmpty());
    assertTrue(queued.isEmpty());
    MailedCode first = codes.send(id, "session").orElseThrow();
    MailedCode overtaken = codes.send(id, "session").orElseThrow();
    MailedCode elsewhere = codes.send(id, "other session").orElseThrow();

    assertEquals(first, overtaken);
    var mailed = List.copyOf(queued.values());
    assertEquals(2, mailed.size());
    assertTrue(mailed.getFirst().contains(first.code().code()));
    assertTrue(mailed.getLast().contains(elsewhere.code().code()));
    assertEquals("alice@example.org", first.email());
    Instant now = Instant.now();
    assertTrue(codes.isUsable(id, first, now));
    assertTrue(codes.isUsable(id, new MailedCode(first.code(), null), now));
    assertFalse(codes.isUsable(id, new MailedCode(first.code(), "former@example.org"), now));
    assertFalse(codes.isUsable(id, first, now.plus(EmailSignInCodes.VALIDITY)));
    assertFalse(codes.isUsable(other, first, now));
    assertFalse(codes.isUsable(id, null, now));
    assertFalse(first.toString().contains(first.code().code()));
    assertEquals(List.of(2L), List.copyOf(counts.values()));
    assertEquals(2, issued.size());
  }

  @Test
  void aCodeWhoseMailWasNeverQueuedIsQueuedByTheNextRequestForTheSameSignIn() {
    var outage = new IllegalStateException("The queue is unavailable");
    assertSame(
        outage,
        assertThrows(
            IllegalStateException.class,
            () ->
                codes(
                        stub(
                            MailService.class,
                            args -> {
                              throw outage;
                            }))
                    .send(id, "session")));
    assertEquals(1, issued.size());

    MailedCode retried = codes(queue()).send(id, "session").orElseThrow();

    assertEquals(List.copyOf(issued.values()), List.of(retried.code()));
    assertEquals(1, queued.size());
    assertTrue(queued.values().iterator().next().contains(retried.code().code()));
    assertEquals(List.of(1L), List.copyOf(counts.values()));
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
