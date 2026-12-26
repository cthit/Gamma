package it.chalmers.gamma.platform.rpc;

/** The codes of the Connect protocol that Gamma answers with, and the HTTP status of each. */
public enum RpcCode {
  UNKNOWN("unknown", 500),
  INVALID_ARGUMENT("invalid_argument", 400),
  NOT_FOUND("not_found", 404),
  PERMISSION_DENIED("permission_denied", 403),
  RESOURCE_EXHAUSTED("resource_exhausted", 429),
  FAILED_PRECONDITION("failed_precondition", 400),
  ABORTED("aborted", 409),
  UNIMPLEMENTED("unimplemented", 501),
  INTERNAL("internal", 500),
  UNAUTHENTICATED("unauthenticated", 401);

  private final String connectName;
  private final int httpStatus;

  RpcCode(String connectName, int httpStatus) {
    this.connectName = connectName;
    this.httpStatus = httpStatus;
  }

  public String connectName() {
    return this.connectName;
  }

  public int httpStatus() {
    return this.httpStatus;
  }
}
