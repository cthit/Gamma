package it.chalmers.gamma.app.mail.domain;

import java.util.Objects;

public sealed interface MailPurpose {
  enum Notice implements MailPurpose {
    SECURITY,
    DAILY_DIGEST
  }

  enum Flow {
    ACTIVATION,
    PASSWORD_RESET,
    EMAIL_CHANGE,
    REGISTRATION,
    SIGN_IN
  }

  record Challenge(Flow flow, String scope, String attempt) implements MailPurpose {
    public Challenge(Flow flow, String scope) {
      this(flow, scope, null);
    }

    public Challenge {
      Objects.requireNonNull(flow);
      if (scope.isBlank()) throw new IllegalArgumentException("Expected a challenge scope");
      if (attempt != null && attempt.isBlank())
        throw new IllegalArgumentException("Expected a challenge attempt");
    }

    @Override
    public String toString() {
      return "Challenge[" + flow + "]";
    }
  }
}
