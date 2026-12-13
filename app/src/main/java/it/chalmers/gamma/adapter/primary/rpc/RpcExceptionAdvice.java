package it.chalmers.gamma.adapter.primary.rpc;

import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.user.domain.UserRepository;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

@RestControllerAdvice(assignableTypes = RpcDispatcher.class)
class RpcExceptionAdvice {

  private static final Logger LOGGER = LoggerFactory.getLogger(RpcExceptionAdvice.class);

  @ExceptionHandler
  void rpc(RpcException error, HttpServletResponse response) throws IOException {
    RpcErrors.write(response, error);
  }

  @ExceptionHandler(AccessGuard.AccessDeniedException.class)
  void denied(HttpServletResponse response) throws IOException {
    RpcErrors.write(
        response, RpcCode.PERMISSION_DENIED, "You are not authorized to view this page.");
  }

  @ExceptionHandler(UserRepository.UserNotFoundException.class)
  void userGone(HttpServletResponse response) throws IOException {
    RpcErrors.write(response, RpcCode.NOT_FOUND, "The user was not found.");
  }

  @ExceptionHandler(StaleDomainObjectException.class)
  void stale(HttpServletResponse response) throws IOException {
    RpcErrors.write(
        response,
        RpcCode.ABORTED,
        "This item was modified by someone else while you were editing it. Reload the page to"
            + " get the latest version, then apply your changes again.");
  }

  @ExceptionHandler(UsableAdminGuard.NoUsableAdminLeftException.class)
  void noUsableAdmin(HttpServletResponse response) throws IOException {
    RpcErrors.write(
        response,
        RpcCode.FAILED_PRECONDITION,
        "No admin would be able to sign in after this change, so it was not saved. At least one"
            + " admin who is not locked must have a passkey.");
  }

  @ExceptionHandler
  void unexpected(RuntimeException error, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    if (error instanceof AccessDeniedException || error instanceof AuthenticationException) {
      throw error;
    }
    LOGGER.error("{} failed", RpcDispatcher.pathOf(request), error);
    RpcErrors.write(response, RpcCode.INTERNAL, "Something went wrong. Try again.");
  }
}
