package it.chalmers.gamma.platform.rpc;

import com.google.protobuf.Descriptors;
import com.google.protobuf.Message;
import it.chalmers.gamma.platform.StorableText;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.transaction.PlatformTransactionManager;
import org.springframework.transaction.TransactionDefinition;
import org.springframework.transaction.support.TransactionTemplate;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Answers the calls of the web, in the Connect protocol. A call is one POST with one message, which
 * is Protobuf or JSON, to a method of one of the {@link RpcService}s.
 */
@RestController
class RpcDispatcher {

  private static final long MAX_REQUEST_BYTES = 256 * 1024;

  private final RpcMethods methods;
  private final TransactionTemplate snapshot;
  private final long maxFileRequestBytes;

  RpcDispatcher(
      RpcMethods methods,
      PlatformTransactionManager transactions,
      @Value("${spring.servlet.multipart.max-request-size}") DataSize maxRequestSize) {
    this.snapshot = new TransactionTemplate(transactions);
    this.snapshot.setReadOnly(true);
    this.snapshot.setIsolationLevel(TransactionDefinition.ISOLATION_REPEATABLE_READ);
    this.methods = methods;
    this.maxFileRequestBytes = maxRequestSize.toBytes();
  }

  private long maxRequestBytes(RpcMethod<?, ?> method) {
    boolean sendsFile =
        method.requestPrototype().getDescriptorForType().getFields().stream()
            .anyMatch(field -> field.getType() == Descriptors.FieldDescriptor.Type.BYTES);
    return sendsFile ? this.maxFileRequestBytes : MAX_REQUEST_BYTES;
  }

  @PostMapping(RpcPath.PREFIX + "{service}/{method}")
  ResponseEntity<byte[]> handle(
      @PathVariable("service") String service,
      @PathVariable("method") String method,
      HttpServletRequest request)
      throws IOException {
    if (!RpcPath.isPlain(request)) {
      throw RpcException.noSuchMethod();
    }
    RpcCodec codec = RpcCodec.forContentType(request.getContentType());
    String encoding = request.getHeader(HttpHeaders.CONTENT_ENCODING);
    if (encoding != null && !encoding.equalsIgnoreCase("identity")) {
      throw new RpcException(RpcCode.UNIMPLEMENTED, "Compressed calls are not supported");
    }

    RpcMethod<?, ?> rpc =
        this.methods.find(service + "/" + method).orElseThrow(RpcException::noSuchMethod).method();

    byte[] body = readBody(request, maxRequestBytes(rpc));
    Message input = codec.decode(rpc.requestPrototype(), body);
    if (!isStorable(input)) {
      throw new RpcException(
          RpcCode.INVALID_ARGUMENT, "The request has characters that can't be saved");
    }

    Message output = rpc.isQuery() ? answerFromOneSnapshot(rpc, input) : rpc.invoke(input);
    return ResponseEntity.ok()
        .contentType(codec.mediaType())
        .cacheControl(CacheControl.noStore())
        .body(codec.encode(output));
  }

  /** A query sees everything as it was at one moment, and can't change anything. */
  private Message answerFromOneSnapshot(RpcMethod<?, ?> rpc, Message input) {
    return this.snapshot.execute(status -> {
      status.setRollbackOnly();
      return rpc.invoke(input);
    });
  }

  private static byte[] readBody(HttpServletRequest request, long maxBytes) throws IOException {
    checkSize(request.getContentLengthLong(), maxBytes);
    try (InputStream in = request.getInputStream()) {
      byte[] body = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, maxBytes + 1));
      checkSize(body.length, maxBytes);
      return body;
    }
  }

  private static void checkSize(long bytes, long maxBytes) {
    if (bytes > maxBytes) {
      throw new RpcException(
          HttpStatus.CONTENT_TOO_LARGE, RpcCode.RESOURCE_EXHAUSTED, "The request is too large");
    }
  }

  static boolean isStorable(Message message) {
    for (Map.Entry<Descriptors.FieldDescriptor, Object> field : message.getAllFields().entrySet()) {
      Descriptors.FieldDescriptor descriptor = field.getKey();
      List<?> values =
          descriptor.isRepeated() ? (List<?>) field.getValue() : List.of(field.getValue());
      for (Object value : values) {
        if (value instanceof String text && !StorableText.isStorable(text)) {
          return false;
        }
        if (value instanceof Message nested && !isStorable(nested)) {
          return false;
        }
      }
    }
    return true;
  }
}
