package it.chalmers.gamma.signin;

import it.chalmers.gamma.access.UserId;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.util.Optional;
import org.jspecify.annotations.Nullable;

record PendingEmailCode(String owner, SentCode sent, @Nullable String email)
    implements Serializable {

  private static final String ATTRIBUTE = "it.chalmers.gamma.security.signin.PendingEmailCode";

  PendingEmailCode(UserId owner, SentCode sent, String email) {
    this(owner.value().toString(), sent, email);
  }

  static Optional<PendingEmailCode> in(@Nullable HttpSession session, UserId owner) {
    return session != null
            && session.getAttribute(ATTRIBUTE) instanceof PendingEmailCode pending
            && owner.value().toString().equals(pending.owner())
        ? Optional.of(pending)
        : Optional.empty();
  }

  void saveIn(HttpSession session) {
    session.setAttribute(ATTRIBUTE, this);
  }

  static void removeFrom(HttpSession session) {
    session.removeAttribute(ATTRIBUTE);
  }

  boolean wasMailedTo(String address) {
    return this.email == null || this.email.equals(address);
  }
}
