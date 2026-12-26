package it.chalmers.gamma.signin.methods;

import it.chalmers.gamma.platform.rpc.RpcContext;
import java.io.Serializable;
import java.util.Optional;
import org.springframework.security.core.context.SecurityContextHolder;

/**
 * Something a person has not finished, kept in the session between two pages.
 *
 * <p>If someone else signs in to the same session, it is not theirs, and they never see it.
 *
 * @param owner the id of the account
 */
record SessionOwned<T extends Serializable>(String owner, T value) implements Serializable {

  static void save(String attribute, Serializable value) {
    var session = RpcContext.request().getSession();
    session.setAttribute(attribute, new SessionOwned<>(currentOwner(), value));
  }

  static <T extends Serializable> Optional<T> find(String attribute, Class<T> type) {
    var session = RpcContext.request().getSession();
    if (!(session.getAttribute(attribute) instanceof SessionOwned<?> owned)) {
      return Optional.empty();
    }
    if (!owned.owner().equals(currentOwner())) {
      session.removeAttribute(attribute);
      return Optional.empty();
    }
    return type.isInstance(owned.value())
        ? Optional.of(type.cast(owned.value()))
        : Optional.empty();
  }

  static void remove(String attribute) {
    RpcContext.request().getSession().removeAttribute(attribute);
  }

  private static String currentOwner() {
    return SecurityContextHolder.getContext().getAuthentication().getName();
  }
}
