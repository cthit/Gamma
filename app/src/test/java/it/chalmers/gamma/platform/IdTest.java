package it.chalmers.gamma.platform;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.UUID;
import org.junit.jupiter.api.Test;

class IdTest {
  @Test
  void fullLengthIdsAreCaseInsensitive() {
    var id = UUID.fromString("12345678-9abc-4def-8123-456789abcdef");

    assertThat(Id.read(id.toString())).contains(id);
    assertThat(Id.read("12345678-9ABC-4DEF-8123-456789ABCDEF")).contains(id);
  }

  @Test
  void abbreviatedIdsAreRejectedEvenWhenJavaCanParseThem() {
    assertThat(UUID.fromString("1-1-1-1-1"))
        .isEqualTo(UUID.fromString("00000001-0001-0001-0001-000000000001"));
    assertThat(Id.read("1-1-1-1-1")).isEmpty();
  }
}
