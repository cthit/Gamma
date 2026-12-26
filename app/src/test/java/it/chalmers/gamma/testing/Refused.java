package it.chalmers.gamma.testing;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import com.google.protobuf.util.JsonFormat;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import it.chalmers.gamma.rpc.v1.Redirect;
import java.util.Base64;
import java.util.LinkedHashMap;
import java.util.Map;

/** An RPC that Gamma answered with an error. Get one with {@link GammaTest#refused}. */
public final class Refused extends RuntimeException {

  private final int status;
  private final String code;
  private final String text;
  private final Map<String, String> fields = new LinkedHashMap<>();
  private String location;
  private boolean sessionEnded;
  private boolean reload;

  Refused(int status, String body) {
    super(status + " " + body);
    this.status = status;
    var json = Struct.newBuilder();
    try {
      JsonFormat.parser().merge(body, json);
      for (Value detail :
          json.getFieldsOrDefault("details", Value.getDefaultInstance())
              .getListValue()
              .getValuesList()) {
        var entry = detail.getStructValue().getFieldsMap();
        read(
            entry.get("type").getStringValue(),
            Base64.getDecoder().decode(entry.get("value").getStringValue()));
      }
    } catch (InvalidProtocolBufferException unreadable) {
      throw new AssertionError("Not an RPC error: " + status + " " + body, unreadable);
    }
    this.code = json.getFieldsOrDefault("code", Value.getDefaultInstance()).getStringValue();
    this.text = json.getFieldsOrDefault("message", Value.getDefaultInstance()).getStringValue();
  }

  private void read(String type, byte[] value) throws InvalidProtocolBufferException {
    if (type.equals(FieldViolations.getDescriptor().getFullName())) {
      FieldViolations.parseFrom(value)
          .getViolationsList()
          .forEach(violation -> this.fields.put(violation.getField(), violation.getMessage()));
    } else if (type.equals(Redirect.getDescriptor().getFullName())) {
      var redirect = Redirect.parseFrom(value);
      this.location = redirect.getLocation();
      this.sessionEnded = redirect.getSessionEnded();
      this.reload = redirect.getReload();
    }
  }

  public int status() {
    return this.status;
  }

  /** The Connect code, such as {@code not_found}. */
  public String code() {
    return this.code;
  }

  /** The text that the user sees. */
  public String text() {
    return this.text;
  }

  /** The messages for each form field, in the order they were reported. */
  public Map<String, String> fields() {
    return this.fields;
  }

  /** The page the user is sent to, or null. */
  public String location() {
    return this.location;
  }

  public boolean sessionEnded() {
    return this.sessionEnded;
  }

  /** Whether the page has to be loaded again to get there. */
  public boolean reload() {
    return this.reload;
  }
}
