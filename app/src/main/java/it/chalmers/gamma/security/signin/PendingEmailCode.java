package it.chalmers.gamma.security.signin;

import it.chalmers.gamma.app.signin.EmailSignInCodes.SentCode;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.util.Objects;
import java.util.Optional;

/**
 * The code mailed to the account that is signing in in this session. Keeping it in the session
 * means that it only works in the browser that gave the password.
 */
public record PendingEmailCode(String owner, SentCode sent) implements Serializable {

  private static final String ATTRIBUTE = PendingEmailCode.class.getName();

  public static void save(HttpSession session, String owner, SentCode sent) {
    session.setAttribute(ATTRIBUTE, new PendingEmailCode(owner, sent));
  }

  public static Optional<SentCode> get(HttpSession session, String owner) {
    if (session != null
        && session.getAttribute(ATTRIBUTE) instanceof PendingEmailCode pending
        && Objects.equals(pending.owner(), owner)) {
      return Optional.of(pending.sent());
    }
    return Optional.empty();
  }

  public static void clear(HttpSession session) {
    if (session != null) {
      session.removeAttribute(ATTRIBUTE);
    }
  }
}
