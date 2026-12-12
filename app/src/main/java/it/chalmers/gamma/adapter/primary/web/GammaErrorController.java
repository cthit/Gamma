package it.chalmers.gamma.adapter.primary.web;

import it.chalmers.gamma.adapter.primary.api.ApiExceptionAdvice;
import it.chalmers.gamma.adapter.primary.spa.SpaShell;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import it.chalmers.gamma.security.oauth2.GammaAuthorizationService;
import jakarta.servlet.RequestDispatcher;
import jakarta.servlet.http.HttpServletRequest;
import java.io.PrintWriter;
import java.io.StringWriter;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.boot.webmvc.error.ErrorController;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.web.bind.annotation.RequestMapping;

/**
 * Renders errors for all request methods. Like Spring Boot's BasicErrorController, clients that
 * accept HTML get the web interface, which shows the error, while other clients (e.g. API clients)
 * get a JSON body.
 */
@Controller
@RequestMapping("/error")
public class GammaErrorController implements ErrorController {

  private static final Logger LOGGER = LoggerFactory.getLogger(GammaErrorController.class);

  private final SpaShell shell;

  public GammaErrorController(SpaShell shell) {
    this.shell = shell;
  }

  @RequestMapping(produces = MediaType.TEXT_HTML_VALUE)
  public ResponseEntity<String> handleErrorHtml(HttpServletRequest request) {
    HttpStatusCode status = getStatus(request);
    Exception exception = getException(request);

    if (exception != null) {
      LOGGER.error("Caught error, rendering error page...", exception);
    }

    SpaShell.ErrorKind kind = SpaShell.ErrorKind.ERROR;
    if (status.value() == HttpStatus.NOT_FOUND.value()) {
      kind = SpaShell.ErrorKind.NOT_FOUND;
    } else if (exception instanceof GammaAuthorizationService.UserNotAllowedRuntimeException) {
      kind = SpaShell.ErrorKind.NO_ACCESS_TO_CLIENT;
    }

    String adminMessage = null;
    if (isAdmin()) {
      if (exception != null) {
        StringWriter sw = new StringWriter();
        exception.printStackTrace(new PrintWriter(sw));
        adminMessage = exception.getMessage() + "\n\n" + sw;
      } else {
        adminMessage = getErrorMessage(request);
      }
    }

    return this.shell.error(status, getReasonPhrase(status), kind, adminMessage);
  }

  @RequestMapping
  public ResponseEntity<ApiExceptionAdvice.ApiErrorBody> handleError(HttpServletRequest request) {
    HttpStatusCode status = getStatus(request);
    Exception exception = getException(request);
    if (exception != null) {
      LOGGER.error("Caught error, returning error response...", exception);
    }

    String reason = getReasonPhrase(status);
    String message = null;
    if (isAdmin()) {
      message = exception != null ? exception.getMessage() : getErrorMessage(request);
    }
    if (message == null || message.isBlank()) {
      message = reason;
    }

    return ResponseEntity.status(status)
        .contentType(MediaType.APPLICATION_JSON)
        .body(new ApiExceptionAdvice.ApiErrorBody(status.value(), reason, message));
  }

  private static HttpStatusCode getStatus(HttpServletRequest request) {
    Object statusCode = request.getAttribute(RequestDispatcher.ERROR_STATUS_CODE);
    if (statusCode == null) {
      return HttpStatus.INTERNAL_SERVER_ERROR;
    }

    try {
      return HttpStatusCode.valueOf(Integer.parseInt(statusCode.toString()));
    } catch (IllegalArgumentException e) {
      return HttpStatus.INTERNAL_SERVER_ERROR;
    }
  }

  private static String getReasonPhrase(HttpStatusCode status) {
    HttpStatus resolved = HttpStatus.resolve(status.value());
    return resolved != null ? resolved.getReasonPhrase() : "Error";
  }

  private static Exception getException(HttpServletRequest request) {
    return request.getAttribute(RequestDispatcher.ERROR_EXCEPTION) instanceof Exception exception
        ? exception
        : null;
  }

  private static String getErrorMessage(HttpServletRequest request) {
    Object errorMessage = request.getAttribute(RequestDispatcher.ERROR_MESSAGE);
    return errorMessage != null ? errorMessage.toString() : null;
  }

  private static boolean isAdmin() {
    return AuthenticationExtractor.getAuthentication() instanceof UserAuthentication userAuth
        && userAuth.isAdmin();
  }
}
