package it.chalmers.gamma.adapter.primary.rpc.security;

import it.chalmers.gamma.app.signin.domain.TotpSecret;
import jakarta.servlet.http.HttpSession;
import java.io.Serializable;
import java.util.Optional;

record PendingTotp(TotpSecret secret, long usedTimeStep) implements Serializable {

  private static final String ATTRIBUTE =
      "it.chalmers.gamma.adapter.primary.rpc.security.PendingTotp";

  static void save(HttpSession session, PendingTotp pending) {
    session.setAttribute(ATTRIBUTE, new SessionOwned<>(SessionOwned.currentOwner(), pending));
  }

  static Optional<PendingTotp> get(HttpSession session) {
    return SessionOwned.get(session, ATTRIBUTE, PendingTotp.class);
  }

  static void clear(HttpSession session) {
    session.removeAttribute(ATTRIBUTE);
  }

  boolean confirmed() {
    return this.usedTimeStep >= 0;
  }
}
