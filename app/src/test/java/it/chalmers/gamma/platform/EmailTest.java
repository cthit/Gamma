package it.chalmers.gamma.platform;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertNotNull;
import static org.junit.jupiter.api.Assertions.assertNull;

import org.junit.jupiter.api.Test;

class EmailTest {
  @Test
  void anAddressIsAsLongAsAnAccountCanStore() {
    String longest = "a".repeat(88) + "@example.org";
    assertEquals(100, longest.length());
    assertNull(Email.RULE.problemWith(longest));
    assertNotNull(Email.RULE.problemWith("a" + longest));
  }
}
