package it.chalmers.gamma.web;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.oauth.GrantPolicy;
import it.chalmers.gamma.platform.SpaShell;
import it.chalmers.gamma.platform.rest.ApiExceptionAdvice;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.jspecify.annotations.Nullable;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Answers what nothing else could, for example when a page does not exist or something is broken.
 * Browsers get a page, and others get JSON. Only administrators are told the details.
 */
@Controller
@RequestMapping("/error")
class ErrorPages implements ErrorController {

  private static final Logger LOGGER = LoggerFactory.getLogger(ErrorPages.class);

  private final SpaShell shell;

  ErrorPages(SpaShell shell) {
    this.shell = shell;
  }

  @RequestMapping(produces = MediaType.TEXT_HTML_VALUE)
  ResponseEntity<String> page(HttpServletRequest request) {
    var failure = Failure.of(request);
    failure.log();
    return this.shell.error(
        failure.status(), failure.reason(), kind(failure), isAdmin() ? failure.everything() : null);
  }

  private static SpaShell.ErrorKind kind(Failure failure) {
    if (failure.status() == HttpStatus.NOT_FOUND) return SpaShell.ErrorKind.NOT_FOUND;
    return failure.exception() instanceof GrantPolicy.MembershipRequired
        ? SpaShell.ErrorKind.NO_ACCESS_TO_CLIENT
        : SpaShell.ErrorKind.ERROR;
  }

  @RequestMapping
  ResponseEntity<ApiExceptionAdvice.ApiErrorBody> json(HttpServletRequest request) {
    var failure = Failure.of(request);
    failure.log();
    String message = isAdmin() ? failure.message() : null;
    if (message == null || message.isBlank()) message = failure.reason();
    return ResponseEntity.status(failure.status())
        .contentType(MediaType.APPLICATION_JSON)
        .body(
            new ApiExceptionAdvice.ApiErrorBody(
                failure.status().value(), failure.reason(), message));
  }

  private static boolean isAdmin() {
    return Caller.isAdmin();
  }

  /** What the server says about the request that failed. */
  private record Failure(
      HttpStatus status, @Nullable Exception exception, @Nullable String serverMessage) {

    static Failure of(HttpServletRequest request) {
      var exception = request.getAttribute(RequestDispatcher.ERROR_EXCEPTION);
      var message = request.getAttribute(RequestDispatcher.ERROR_MESSAGE);
      return new Failure(
          status(request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE)),
          exception instanceof Exception known ? known : null,
          message == null ? null : message.toString());
    }

    private static HttpStatus status(@Nullable Object code) {
      var status = code instanceof Integer number ? HttpStatus.resolve(number) : null;
      return status == null ? HttpStatus.INTERNAL_SERVER_ERROR : status;
    }

    String reason() {
      return this.status.getReasonPhrase();
    }

    void log() {
      if (this.exception != null) LOGGER.error("A request failed", this.exception);
    }

    @Nullable String message() {
      return this.exception == null ? this.serverMessage : this.exception.getMessage();
    }

    @Nullable String everything() {
      if (this.exception == null) return this.serverMessage;
      var trace = new StringWriter();
      this.exception.printStackTrace(new PrintWriter(trace));
      return this.exception.getMessage() + "\n\n" + trace;
    }
  }
}
