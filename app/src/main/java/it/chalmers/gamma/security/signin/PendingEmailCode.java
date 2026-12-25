package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.EmailSignInCodes.MailedCode;
import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;

public record PendingEmailCode(String owner, SentCode sent, String email) implements Serializable {

  private static final String ATTRIBUTE = "it.chalmers.gamma.security.signin.PendingEmailCode";

  public static void save(HttpSession session, String owner, MailedCode mailed) {
    session.setAttribute(ATTRIBUTE, new PendingEmailCode(owner, mailed.code(), mailed.email()));
  }

  public static Optional<MailedCode> get(HttpSession session, String owner) {
    if (session != null
        && session.getAttribute(ATTRIBUTE) instanceof PendingEmailCode pending
        && Objects.equals(pending.owner(), owner)) {
      return Optional.of(new MailedCode(pending.sent(), pending.email()));
    }
    return Optional.empty();
  }

  public static void clear(HttpSession session) {
    if (session != null) {
      session.removeAttribute(ATTRIBUTE);
    }
  }
}
