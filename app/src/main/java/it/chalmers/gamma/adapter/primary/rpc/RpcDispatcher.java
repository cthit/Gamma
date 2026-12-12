package it.chalmers.gamma.adapter.primary.rpc;

import com.google.protobuf.Descriptors;
import com.google.protobuf.Message;
import it.chalmers.gamma.app.validation.StorableText;
import jakarta.servlet.http.HttpServletRequest;
import java.io.IOException;
import java.io.InputStream;
import java.util.HashMap;
import java.util.List;
import java.util.Map;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.http.CacheControl;
import org.springframework.http.HttpHeaders;
import org.springframework.http.HttpStatus;
import org.springframework.http.ResponseEntity;
import org.springframework.util.unit.DataSize;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.PostMapping;
import org.springframework.web.bind.annotation.RestController;

/**
 * Serves the {@link RpcService}s with the unary part of the <a
 * href="https://connectrpc.com/docs/protocol">Connect protocol</a>: a POST to {@code
 * /rpc/<package>.<Service>/<Method>} with the request message as binary protobuf ({@code
 * application/proto}) or JSON ({@code application/json}), answered with the response message in the
 * same format, or a JSON error.
 *
 * <p>Calls are part of the browser session. {@link RpcOriginFilter} first turns away every call
 * that doesn't come from Gamma's own pages, and then the web security filter chain checks the
 * session, sign-in steps and CSRF token before a call gets here.
 */
@RestController
public class RpcDispatcher {

  public static final String PATH = "/rpc/";

  /**
   * The path of a request as Tomcat's filter mappings, Spring Security and Spring MVC match it:
   * decoded and normalised. {@code getRequestURI()} is neither, so {@code /%72pc/} would not look
   * like a call there while it is one everywhere else.
   */
  public static String pathOf(HttpServletRequest request) {
    String servletPath = request.getServletPath();
    String pathInfo = request.getPathInfo();
    return (servletPath == null ? "" : servletPath) + (pathInfo == null ? "" : pathInfo);
  }

  /** Whether a request is a call of the web interface, by the path it is dispatched by. */
  public static boolean isCall(HttpServletRequest request) {
    return pathOf(request).startsWith(PATH);
  }

  /**
   * Whether a call's url is written exactly as Gamma's pages write it: {@code /rpc/} and the
   * method's name, with nothing encoded or left for normalising. Anything else is not one of
   * Gamma's own calls, so it is turned away before it can be mistaken for something else.
   */
  public static boolean isPlainCallPath(HttpServletRequest request) {
    String uri = request.getRequestURI();
    String contextPath = request.getContextPath() == null ? "" : request.getContextPath();
    if (uri == null || !uri.startsWith(contextPath + PATH)) {
      return false;
    }
    return uri.substring(contextPath.length()).equals(pathOf(request));
  }

  /**
   * The most a call may send, unless it sends a file: little enough that buffering it costs next to
   * nothing, whoever sends it. The largest forms send every chosen user's id, such as everyone who
   * is GDPR trained, at about 40 bytes each, so this leaves room for thousands.
   */
  static final long MAX_REQUEST_BYTES = 256 * 1024;

  private final Map<String, RpcMethod<?, ?>> methods = new HashMap<>();
  private final long maxFileRequestBytes;

  public RpcDispatcher(
      List<RpcService> services,
      @Value("${spring.servlet.multipart.max-request-size}") DataSize maxRequestSize) {
    for (RpcService service : services) {
      RpcServiceDefinition definition = service.rpcDefinition();
      for (RpcMethod<?, ?> method : definition.methods()) {
        String key = definition.name() + "/" + method.name();
        if (this.methods.put(key, method) != null) {
          throw new IllegalStateException(key + " is implemented more than once");
        }
      }
    }
    this.maxFileRequestBytes = maxRequestSize.toBytes();
  }

  /**
   * The most a call of {@code method} may send. Only calls that send a file, such as an image, as a
   * bytes field may send as much as an upload may be.
   */
  private long maxRequestBytes(RpcMethod<?, ?> method) {
    boolean sendsFile =
        method.requestPrototype().getDescriptorForType().getFields().stream()
            .anyMatch(field -> field.getType() == Descriptors.FieldDescriptor.Type.BYTES);
    return sendsFile ? this.maxFileRequestBytes : MAX_REQUEST_BYTES;
  }

  @PostMapping(PATH + "{service}/{method}")
  public ResponseEntity<byte[]> handle(
      @PathVariable("service") String service,
      @PathVariable("method") String method,
      HttpServletRequest request)
      throws IOException {
    // RpcOriginFilter turns these away already. Never serve one that got past it some other way.
    if (!isPlainCallPath(request)) {
      throw RpcException.noSuchMethod();
    }
    RpcCodec codec = RpcCodec.forContentType(request.getContentType());
    String encoding = request.getHeader(HttpHeaders.CONTENT_ENCODING);
    if (encoding != null && !encoding.equalsIgnoreCase("identity")) {
      throw new RpcException(RpcCode.UNIMPLEMENTED, "Compressed calls are not supported");
    }

    RpcMethod<?, ?> rpc = this.methods.get(service + "/" + method);
    if (rpc == null) {
      throw RpcException.noSuchMethod();
    }

    byte[] body = readBody(request, maxRequestBytes(rpc));
    Message input = codec.decode(rpc.requestPrototype(), body);
    if (!isStorable(input)) {
      throw new RpcException(
          RpcCode.INVALID_ARGUMENT, "The request has characters that can't be saved");
    }

    return ResponseEntity.ok()
        .contentType(codec.mediaType())
        .cacheControl(CacheControl.noStore())
        .body(codec.encode(rpc.invoke(input)));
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

  /**
   * Whether every text of a request, in messages within it too, is text that PostgreSQL can store
   * and compare (see {@link StorableText}). Checked here for every method, before any of them uses
   * it, as names, searches and the names a change was made from all end up in queries.
   */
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
