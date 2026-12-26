package it.chalmers.gamma.platform.rpc;

import it.chalmers.gamma.platform.Refusal;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;

/** Turns what a call throws into its answer. */
@RestControllerAdvice(assignableTypes = RpcDispatcher.class)
class RpcExceptionAdvice {

  private static final Logger LOGGER = LoggerFactory.getLogger(RpcExceptionAdvice.class);

  @ExceptionHandler
  void rpc(RpcException error, HttpServletResponse response) throws IOException {
    RpcErrors.write(response, error);
  }

  @ExceptionHandler
  void refused(Refusal refusal, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    LOGGER.info("{}: {} by {}", RpcPath.of(request), refusal.kind(), refusal.where());
    RpcErrors.write(response, RpcException.of(refusal));
  }

  @ExceptionHandler
  void unexpected(RuntimeException error, HttpServletRequest request, HttpServletResponse response)
      throws IOException {
    if (error instanceof AccessDeniedException || error instanceof AuthenticationException) {
      throw error;
    }
    LOGGER.error("{} failed", RpcPath.of(request), error);
    RpcErrors.write(response, RpcCode.INTERNAL, "Something went wrong. Try again.");
  }
}
