package it.chalmers.gamma.app.common;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;

class EmailTest {
  @Test
  void anAddressIsAsLongAsAnAccountCanStore() {
    String longest = "a".repeat(88) + "@example.org";
    assertEquals(100, longest.length());
    assertEquals(longest, new Email(longest).value());
    assertThrows(IllegalArgumentException.class, () -> new Email("a" + longest));
  }
}
