package it.chalmers.gamma.adapter.primary.rpc;

import com.google.protobuf.ListValue;
import com.google.protobuf.Message;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;
import java.util.List;
import org.springframework.http.HttpHeaders;
import org.springframework.http.MediaType;

/** Writes Connect protocol errors: a JSON body with the code, message and typed details. */
public final class RpcErrors {

  private static final Base64.Encoder BASE64 = Base64.getEncoder().withoutPadding();

  private RpcErrors() {}

  public static void write(HttpServletResponse response, RpcException error) throws IOException {
    write(response, error.httpStatus(), error.code(), error.getMessage(), error.details());
  }

  public static void write(
      HttpServletResponse response, RpcCode code, String message, Message... details)
      throws IOException {
    write(response, code.httpStatus(), code, message, List.of(details));
  }

  private static void write(
      HttpServletResponse response, int status, RpcCode code, String message, List<Message> details)
      throws IOException {
    byte[] bytes = RpcCodec.JSON.encode(body(code, message, details));
    response.resetBuffer();
    response.setStatus(status);
    response.setContentType(MediaType.APPLICATION_JSON_VALUE);
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setHeader(HttpHeaders.CACHE_CONTROL, "no-store");
    response.getOutputStream().write(bytes);
  }

  private static Struct body(RpcCode code, String message, List<Message> details) {
    Struct.Builder body = Struct.newBuilder().putFields("code", text(code.connectName()));
    if (message != null && !message.isEmpty()) {
      body.putFields("message", text(message));
    }
    if (!details.isEmpty()) {
      ListValue.Builder list = ListValue.newBuilder();
      for (Message detail : details) {
        list.addValues(
            Value.newBuilder()
                .setStructValue(
                    Struct.newBuilder()
                        .putFields("type", text(detail.getDescriptorForType().getFullName()))
                        .putFields("value", text(BASE64.encodeToString(detail.toByteArray())))));
      }
      body.putFields("details", Value.newBuilder().setListValue(list).build());
    }
    return body.build();
  }

  private static Value text(String value) {
    return Value.newBuilder().setStringValue(value).build();
  }
}
