package it.chalmers.gamma.adapter.primary.rpc;

import com.google.protobuf.Descriptors;
import com.google.protobuf.InvalidProtocolBufferException;
import com.google.protobuf.Message;
import com.google.protobuf.util.JsonFormat;
import it.chalmers.gamma.app.admin.UsableAdminGuard;
import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.validation.StorableText;
import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.io.IOException;
import java.io.InputStream;
import java.nio.charset.StandardCharsets;
import java.util.HashMap;
import java.util.List;
import java.util.Locale;
import java.util.Map;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.beans.factory.annotation.Value;
import org.springframework.security.access.AccessDeniedException;
import org.springframework.security.core.AuthenticationException;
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

  private static final Logger LOGGER = LoggerFactory.getLogger(RpcDispatcher.class);
  private static final JsonFormat.Parser JSON_PARSER = JsonFormat.parser();
  private static final JsonFormat.Printer JSON_PRINTER =
      JsonFormat.printer().omittingInsignificantWhitespace();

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

  private enum Format {
    PROTO("application/proto"),
    JSON("application/json");

    private final String contentType;

    Format(String contentType) {
      this.contentType = contentType;
    }

    static Format of(String contentType) {
      if (contentType == null) {
        return null;
      }
      String type = contentType.split(";", 2)[0].trim().toLowerCase(Locale.ROOT);
      for (Format format : values()) {
        if (format.contentType.equals(type)) {
          return format;
        }
      }
      return null;
    }
  }

  @PostMapping(PATH + "{service}/{method}")
  public void handle(
      @PathVariable("service") String service,
      @PathVariable("method") String method,
      HttpServletRequest request,
      HttpServletResponse response)
      throws IOException {
    // RpcOriginFilter turns these away already. Never serve one that got past it some other way.
    if (!isPlainCallPath(request)) {
      RpcErrors.write(response, RpcCode.UNIMPLEMENTED, "No such method");
      response.setStatus(HttpServletResponse.SC_NOT_FOUND);
      return;
    }
    Format format = Format.of(request.getContentType());
    if (format == null) {
      RpcErrors.write(
          response, RpcCode.UNKNOWN, "Calls must be application/proto or application/json");
      response.setStatus(HttpServletResponse.SC_UNSUPPORTED_MEDIA_TYPE);
      return;
    }
    String encoding = request.getHeader("Content-Encoding");
    if (encoding != null && !encoding.equalsIgnoreCase("identity")) {
      RpcErrors.write(response, RpcCode.UNIMPLEMENTED, "Compressed calls are not supported");
      return;
    }

    RpcMethod<?, ?> rpc = this.methods.get(service + "/" + method);
    if (rpc == null) {
      RpcErrors.write(response, RpcCode.UNIMPLEMENTED, "No such method");
      response.setStatus(HttpServletResponse.SC_NOT_FOUND);
      return;
    }

    byte[] body = readBody(request, maxRequestBytes(rpc));
    if (body == null) {
      RpcErrors.write(response, RpcCode.RESOURCE_EXHAUSTED, "The request is too large");
      response.setStatus(413);
      return;
    }

    Message input;
    try {
      input = parse(format, rpc.requestPrototype(), body);
    } catch (InvalidProtocolBufferException e) {
      RpcErrors.write(response, RpcCode.INVALID_ARGUMENT, "The request could not be read");
      return;
    }
    if (!isStorable(input)) {
      RpcErrors.write(
          response, RpcCode.INVALID_ARGUMENT, "The request has characters that can't be saved");
      return;
    }

    Message output;
    try {
      output = rpc.invoke(input);
    } catch (RpcException e) {
      RpcErrors.write(response, e);
      return;
    } catch (AccessDeniedException | AuthenticationException e) {
      // Spring Security's ExceptionTranslationFilter answers these, like for any other request.
      throw e;
    } catch (AccessGuard.AccessDeniedException e) {
      RpcErrors.write(
          response, RpcCode.PERMISSION_DENIED, "You are not authorized to view this page.");
      return;
    } catch (StaleDomainObjectException e) {
      RpcErrors.write(
          response,
          RpcCode.ABORTED,
          "This item was modified by someone else while you were editing it. Reload the page to"
              + " get the latest version, then apply your changes again.");
      return;
    } catch (UsableAdminGuard.NoUsableAdminLeftException e) {
      RpcErrors.write(
          response,
          RpcCode.FAILED_PRECONDITION,
          "No admin would be able to sign in after this change, so it was not saved. At least one"
              + " admin who is not locked must have a passkey.");
      return;
    } catch (RuntimeException e) {
      LOGGER.error("{}/{} failed", service, method, e);
      RpcErrors.write(response, RpcCode.INTERNAL, "Something went wrong. Try again.");
      return;
    }

    byte[] bytes =
        switch (format) {
          case PROTO -> output.toByteArray();
          case JSON -> JSON_PRINTER.print(output).getBytes(StandardCharsets.UTF_8);
        };
    response.setStatus(HttpServletResponse.SC_OK);
    response.setContentType(format.contentType);
    response.setHeader("Cache-Control", "no-store");
    response.setContentLength(bytes.length);
    response.getOutputStream().write(bytes);
  }

  private static byte[] readBody(HttpServletRequest request, long maxBytes) throws IOException {
    if (request.getContentLengthLong() > maxBytes) {
      return null;
    }
    try (InputStream in = request.getInputStream()) {
      byte[] body = in.readNBytes((int) Math.min(Integer.MAX_VALUE - 8, maxBytes + 1));
      return body.length > maxBytes ? null : body;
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

  private static Message parse(Format format, Message prototype, byte[] body)
      throws InvalidProtocolBufferException {
    return switch (format) {
      case PROTO -> prototype.getParserForType().parseFrom(body);
      case JSON -> {
        Message.Builder builder = prototype.newBuilderForType();
        JSON_PARSER.merge(new String(body, StandardCharsets.UTF_8), builder);
        yield builder.build();
      }
    };
  }
}
