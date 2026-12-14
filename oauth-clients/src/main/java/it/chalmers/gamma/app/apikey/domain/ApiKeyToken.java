package it.chalmers.gamma.app.apikey.domain;

import it.chalmers.gamma.app.Tokens;
import java.util.Objects;
import java.util.function.Function;
import java.util.regex.Pattern;

public record ApiKeyToken(String value) {

  private static final Pattern apiKeyTokenStartPattern = Pattern.compile("^\\{bcrypt}.+");

  public ApiKeyToken {
    Objects.requireNonNull(value);

    if (!apiKeyTokenStartPattern.matcher(value).matches()) {
      throw new IllegalArgumentException("Api key rawToken not encrypted properly");
    }
  }

  public record GeneratedApiKeyToken(ApiKeyToken apiKeyToken, String rawToken) {}

  public static GeneratedApiKeyToken generate(Function<String, String> passwordEncoder) {
    String value =
        Tokens.generate(
            32,
            Tokens.CharacterTypes.LOWERCASE,
            Tokens.CharacterTypes.UPPERCASE,
            Tokens.CharacterTypes.NUMBERS);
    return new GeneratedApiKeyToken(new ApiKeyToken(passwordEncoder.apply(value)), value);
  }

  @Override
  public String toString() {
    return "<value redacted>";
  }
}
