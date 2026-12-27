package it.chalmers.gamma.signin;

import static org.assertj.core.api.Assertions.assertThat;

import java.util.stream.Stream;
import org.junit.jupiter.api.Test;

class SentCodeTest {

  @Test
  void everyCodeHasSixDigitsAlsoOneThatStartsWithZero() {
    var codes = Stream.generate(SentCode::generate).limit(500).map(SentCode::code).toList();

    assertThat(codes)
        .allMatch(code -> code.matches("[0-9]{6}"))
        .anyMatch(code -> code.startsWith("0"));
  }
}
