package it.chalmers.gamma.adapter.primary.rpc;

import jakarta.servlet.http.HttpServletRequest;
import jakarta.servlet.http.HttpServletResponse;
import java.util.Objects;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class RpcContext {

  private RpcContext() {}

  public static HttpServletRequest request() {
    return attributes().getRequest();
  }

  public static HttpServletResponse response() {
    return Objects.requireNonNull(attributes().getResponse(), "No response for this call");
  }

  private static ServletRequestAttributes attributes() {
    return (ServletRequestAttributes) RequestContextHolder.currentRequestAttributes();
  }
}
