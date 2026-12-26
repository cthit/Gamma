package it.chalmers.gamma.platform.rpc;

import com.google.protobuf.Message;
import it.chalmers.gamma.platform.LocalPath;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.Redirect;
import java.util.List;
import org.springframework.http.HttpStatus;

/**
 * An answer other than the message a call asked for. Rules throw {@link Refusal} instead, so this
 * is for what only the web has, such as being sent to another page.
 */
public class RpcException extends RuntimeException {

  private final RpcCode code;
  private final List<Message> details;
  private final int httpStatus;

  public RpcException(RpcCode code, String message, Message... details) {
    this(code.httpStatus(), code, message, details);
  }

  RpcException(HttpStatus status, RpcCode code, String message) {
    this(status.value(), code, message);
  }

  private RpcException(int httpStatus, RpcCode code, String message, Message... details) {
    super(message);
    this.httpStatus = httpStatus;
    this.code = code;
    this.details = List.of(details);
  }

  int httpStatus() {
    return this.httpStatus;
  }

  static RpcException noSuchMethod() {
    return new RpcException(HttpStatus.NOT_FOUND, RpcCode.UNIMPLEMENTED, "No such method");
  }

  static RpcException of(Refusal refusal) {
    return switch (refusal.kind()) {
      case INVALID -> {
        var violations = FieldViolations.newBuilder();
        for (var field : refusal.fields()) {
          violations.addViolations(
              FieldViolation.newBuilder().setField(field.name()).setMessage(field.problem()));
        }
        yield new RpcException(RpcCode.INVALID_ARGUMENT, refusal.getMessage(), violations.build());
      }
      case NOT_FOUND -> new RpcException(RpcCode.NOT_FOUND, refusal.getMessage());
      case DENIED -> new RpcException(RpcCode.PERMISSION_DENIED, refusal.getMessage());
      case NOT_POSSIBLE -> new RpcException(RpcCode.FAILED_PRECONDITION, refusal.getMessage());
      case CHANGED -> new RpcException(RpcCode.ABORTED, refusal.getMessage());
    };
  }

  public RpcCode code() {
    return this.code;
  }

  public List<Message> details() {
    return this.details;
  }

  /** Tells the web to open another page of Gamma, which the person has to pass first. */
  public static RpcException redirect(String location) {
    return new RpcException(
        RpcCode.UNAUTHENTICATED, "Continue on another page", to(location).build());
  }

  /** The same, after the session ended. The web then forgets what it has loaded. */
  public static RpcException sessionEnded(String location) {
    return new RpcException(
        RpcCode.UNAUTHENTICATED, "Sign in again", to(location).setSessionEnded(true).build());
  }

  private static Redirect.Builder to(String location) {
    if (!LocalPath.is(location)) {
      throw new IllegalArgumentException("Not a same-origin path: " + location);
    }
    return Redirect.newBuilder().setLocation(location);
  }
}
