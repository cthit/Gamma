package it.chalmers.gamma.adapter.primary.rpc;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.ListValue;
import com.google.protobuf.Message;
import com.google.protobuf.Struct;
import com.google.protobuf.Value;
import com.google.protobuf.util.JsonFormat;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.nio.charset.StandardCharsets;
import java.util.Base64;

/** Writes Connect protocol errors: a JSON body with the code, message and typed details. */
public final class RpcErrors {

  private static final JsonFormat.Printer PRINTER =
      JsonFormat.printer().omittingInsignificantWhitespace();

  private RpcErrors() {}

  public static void write(HttpServletResponse response, RpcException error) throws IOException {
    write(response, error.code(), error.getMessage(), error.details().toArray(Message[]::new));
  }

  public static void write(
      HttpServletResponse response, RpcCode code, String message, Message... details)
      throws IOException {
    Struct.Builder body =
        Struct.newBuilder()
            .putFields("code", Value.newBuilder().setStringValue(code.connectName()).build());
    if (message != null && !message.isEmpty()) {
      body.putFields("message", Value.newBuilder().setStringValue(message).build());
    }
    if (details.length > 0) {
      ListValue.Builder list = ListValue.newBuilder();
      for (Message detail : details) {
        list.addValues(
            Value.newBuilder()
                .setStructValue(
                    Struct.newBuilder()
                        .putFields(
                            "type",
                            Value.newBuilder()
                                .setStringValue(detail.getDescriptorForType().getFullName())
                                .build())
                        .putFields(
                            "value",
                            Value.newBuilder()
                                .setStringValue(
                                    Base64.getEncoder()
                                        .withoutPadding()
                                        .encodeToString(detail.toByteArray()))
                                .build())));
      }
      body.putFields("details", Value.newBuilder().setListValue(list).build());
    }

    String json;
    try {
      json = PRINTER.print(body);
    } catch (InvalidProtocolBufferException e) {
      throw new IllegalStateException(e);
    }

    response.resetBuffer();
    response.setStatus(code.httpStatus());
    response.setContentType("application/json");
    response.setCharacterEncoding(StandardCharsets.UTF_8.name());
    response.setHeader("Cache-Control", "no-store");
    response.getOutputStream().write(json.getBytes(StandardCharsets.UTF_8));
  }
}
