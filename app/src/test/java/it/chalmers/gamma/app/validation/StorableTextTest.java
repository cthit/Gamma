package it.chalmers.gamma.app.validation;

import static org.junit.jupiter.api.Assertions.assertFalse;
import static org.junit.jupiter.api.Assertions.assertTrue;

import java.util.List;
import org.junit.jupiter.api.Test;

class StorableTextTest {

  @Test
  void aNulCharacterOrALoneSurrogateCantBeStored() {
    for (String text : List.of("\0", "a\0", "\uD800", "a\uD800", "\uDC00a", "\uDC00\uD800")) {
      assertFalse(StorableText.isStorable(text), text);
    }
  }

  @Test
  void anyOtherTextCan() {
    for (String text : List.of("", "Big boss", "Räksmörgås", "🐟", "tab\tand\nnewline")) {
      assertTrue(StorableText.isStorable(text), text);
    }
  }
}
