package it.chalmers.gamma.platform.rpc;

import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.util.JsonFormat;
import java.nio.charset.StandardCharsets;
import java.util.Locale;
import org.springframework.http.HttpStatus;
import org.springframework.http.MediaType;

/** The two ways to write a message in a call. */
enum RpcCodec {
  PROTO(new MediaType("application", "proto")),
  JSON(MediaType.APPLICATION_JSON);

  private static final JsonFormat.Parser PARSER = JsonFormat.parser();
  private static final JsonFormat.Printer PRINTER =
      JsonFormat.printer().omittingInsignificantWhitespace();

  private final MediaType mediaType;

  RpcCodec(MediaType mediaType) {
    this.mediaType = mediaType;
  }

  MediaType mediaType() {
    return this.mediaType;
  }

  static RpcCodec forContentType(String contentType) {
    if (contentType != null) {
      String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
      for (RpcCodec codec : values()) {
        if (codec.mediaType.toString().equals(type)) {
          return codec;
        }
      }
    }
    throw new RpcException(
        HttpStatus.UNSUPPORTED_MEDIA_TYPE,
        RpcCode.UNKNOWN,
        "Calls must be application/proto or application/json");
  }

  Message decode(Message prototype, byte[] body) {
    try {
      return switch (this) {
        case PROTO -> prototype.getParserForType().parseFrom(body);
        case JSON -> {
          Message.Builder builder = prototype.newBuilderForType();
          PARSER.merge(new String(body, StandardCharsets.UTF_8), builder);
          yield builder.build();
        }
      };
    } catch (InvalidProtocolBufferException error) {
      throw new RpcException(RpcCode.INVALID_ARGUMENT, "The request could not be read");
    }
  }

  byte[] encode(Message message) throws InvalidProtocolBufferException {
    return switch (this) {
      case PROTO -> message.toByteArray();
      case JSON -> PRINTER.print(message).getBytes(StandardCharsets.UTF_8);
    };
  }
}
