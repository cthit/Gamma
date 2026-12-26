package it.chalmers.gamma.platform.rest;

import it.chalmers.gamma.platform.Refusal;
import jakarta.servlet.http.HttpServletRequest;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.core.Ordered;
import org.springframework.core.annotation.Order;
import org.springframework.http.HttpStatus;
import org.springframework.http.HttpStatusCode;
import org.springframework.http.MediaType;
import org.springframework.http.ResponseEntity;
import org.springframework.web.bind.annotation.ExceptionHandler;
import org.springframework.web.bind.annotation.RestControllerAdvice;
import org.springframework.web.server.ResponseStatusException;

/** Answers failures under /api as JSON. */
@Order(Ordered.HIGHEST_PRECEDENCE)
@RestControllerAdvice(annotations = PublicApi.class)
public class ApiExceptionAdvice {

  private static final Logger LOGGER = LoggerFactory.getLogger(ApiExceptionAdvice.class);

  public record ApiErrorBody(int status, String error, String message) {}

  @ExceptionHandler
  ResponseEntity<ApiErrorBody> failed(ResponseStatusException failure) {
    return answer(failure.getStatusCode(), failure.getReason());
  }

  @ExceptionHandler
  ResponseEntity<ApiErrorBody> refused(Refusal refusal, HttpServletRequest request) {
    LOGGER.info("{}: {} by {}", request.getServletPath(), refusal.kind(), refusal.where());
    return switch (refusal.kind()) {
      case DENIED -> answer(HttpStatus.FORBIDDEN, "FORBIDDEN");
      case NOT_FOUND -> answer(HttpStatus.NOT_FOUND, refusal.getMessage());
      case CHANGED -> answer(HttpStatus.CONFLICT, refusal.getMessage());
      case INVALID, NOT_POSSIBLE -> answer(HttpStatus.BAD_REQUEST, refusal.getMessage());
    };
  }

  private static ResponseEntity<ApiErrorBody> answer(HttpStatusCode code, String reason) {
    HttpStatus status = HttpStatus.resolve(code.value());
    String error = status != null ? status.getReasonPhrase() : "Unknown";
    return ResponseEntity.status(code)
        .contentType(MediaType.APPLICATION_JSON)
        .body(new ApiErrorBody(code.value(), error, reason != null ? reason : error));
  }
}
