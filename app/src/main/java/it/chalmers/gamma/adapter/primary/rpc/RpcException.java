package it.chalmers.gamma.adapter.primary.rpc;

import com.google.protobuf.Message;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.Redirect;
import java.util.List;

/**
 * Ends a call with a Connect error. The message is shown to the user, so it must be written for
 * them and must not reveal anything they may not know.
 */
public class RpcException extends RuntimeException {

  private final RpcCode code;
  private final List<Message> details;

  public RpcException(RpcCode code, String message, Message... details) {
    super(message);
    this.code = code;
    this.details = List.of(details);
  }

  public RpcCode code() {
    return this.code;
  }

  public List<Message> details() {
    return this.details;
  }

  public static RpcException notFound(String message) {
    return new RpcException(RpcCode.NOT_FOUND, message);
  }

  public static RpcException permissionDenied(String message) {
    return new RpcException(RpcCode.PERMISSION_DENIED, message);
  }

  public static RpcException failedPrecondition(String message) {
    return new RpcException(RpcCode.FAILED_PRECONDITION, message);
  }

  /** Someone else changed what the call changes since the page was loaded. */
  public static RpcException aborted(String message) {
    return new RpcException(RpcCode.ABORTED, message);
  }

  /** A single invalid field of the request. */
  public static RpcException invalidField(String field, String message) {
    return invalidFields(
        FieldViolations.newBuilder()
            .addViolations(FieldViolation.newBuilder().setField(field).setMessage(message))
            .build());
  }

  public static RpcException invalidFields(FieldViolations violations) {
    String message =
        violations.getViolationsCount() == 1
            ? violations.getViolations(0).getMessage()
            : "Some fields are not valid";
    return new RpcException(RpcCode.INVALID_ARGUMENT, message, violations);
  }

  /**
   * Sends the browser to another page of Gamma, which the web interface loads in full. Use it for
   * sign-in steps, and after changes that end the session.
   */
  public static RpcException redirect(String location) {
    if (!PageRedirectsSupport.isSamePath(location)) {
      throw new IllegalArgumentException("Not a same-origin path: " + location);
    }
    return new RpcException(
        RpcCode.UNAUTHENTICATED,
        "Continue on another page",
        Redirect.newBuilder().setLocation(location).build());
  }

  /**
   * Sends the browser to {@code location} after a change that ended the session, such as removing
   * the password: the web interface goes there whatever the user did meanwhile, as the change was
   * made and nothing else works any more.
   */
  public static RpcException sessionEnded(String location) {
    if (!PageRedirectsSupport.isSamePath(location)) {
      throw new IllegalArgumentException("Not a same-origin path: " + location);
    }
    return new RpcException(
        RpcCode.UNAUTHENTICATED,
        "Sign in again",
        Redirect.newBuilder().setLocation(location).setSessionEnded(true).build());
  }
}
