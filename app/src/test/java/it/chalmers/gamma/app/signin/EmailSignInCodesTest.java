package it.chalmers.gamma.app.signin;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import java.time.Instant;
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
  void theCodeIsNotPartOfItsDescription() {
    assertFalse(new SentCode("123456", Instant.now()).toString().contains("123456"));
  }
}
