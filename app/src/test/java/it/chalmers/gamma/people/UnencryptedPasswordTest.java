package it.chalmers.gamma.people;

import static org.junit.jupiter.api.Assertions.assertDoesNotThrow;
import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;
import static org.junit.jupiter.api.Assertions.assertTrue;

import it.chalmers.gamma.platform.FailedValidation;
import it.chalmers.gamma.people.UnencryptedPassword;
import it.chalmers.gamma.people.UnencryptedPassword.UnencryptedPasswordValidator;
import org.junit.jupiter.api.Test;
import org.springframework.security.crypto.bcrypt.BCryptPasswordEncoder;

class UnencryptedPasswordTest {

  @Test
  void aPasswordIsRefusedUpFrontWhenItIsLongerThanCanBeHashed() {
    String longest = "a".repeat(72);
    assertDoesNotThrow(() -> new UnencryptedPassword(longest));
    assertDoesNotThrow(() -> new BCryptPasswordEncoder(4).encode(longest));

    assertTrue(
        new BCryptPasswordEncoder(4)
            .matches(longest + "more", new BCryptPasswordEncoder(4).encode(longest)),
        "A password hashed before the limit still verifies when typed in full");

    for (String tooLong : new String[] {"a".repeat(73), "å".repeat(37)}) {
      assertEquals(
          "Must be at most 72 bytes",
          ((FailedValidation) new UnencryptedPasswordValidator().validate(tooLong)).message());
      assertThrows(IllegalArgumentException.class, () -> new UnencryptedPassword(tooLong));
      assertThrows(
          IllegalArgumentException.class, () -> new BCryptPasswordEncoder(4).encode(tooLong));
    }
  }
}
