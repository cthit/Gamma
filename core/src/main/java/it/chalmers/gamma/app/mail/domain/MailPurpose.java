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

  record Challenge(Flow flow, String scope) implements MailPurpose {
    public Challenge {
      Objects.requireNonNull(flow);
      if (scope.isBlank()) throw new IllegalArgumentException("Expected a challenge scope");
    }

    @Override
    public String toString() {
      return "Challenge[" + flow + "]";
    }
  }
}
