package it.chalmers.gamma.testing;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import it.chalmers.gamma.platform.rpc.RpcCode;
import it.chalmers.gamma.platform.rpc.RpcException;
import it.chalmers.gamma.rpc.v1.FieldViolation;
import it.chalmers.gamma.rpc.v1.FieldViolations;
import java.util.List;
import org.junit.jupiter.api.function.Executable;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.mock.web.MockHttpServletResponse;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

public final class RpcTestSupport {

  private RpcTestSupport() {}

  public static MockHttpServletRequest callFrom(MockHttpServletRequest browser) {
    MockHttpServletRequest request = new MockHttpServletRequest();
    request.setSession(browser.getSession());
    RequestContextHolder.setRequestAttributes(
        new ServletRequestAttributes(request, new MockHttpServletResponse()));
    return request;
  }

  public static void reset() {
    RequestContextHolder.resetRequestAttributes();
  }

  public static List<String> invalidFields(Executable call) {
    RpcException error = assertThrows(RpcException.class, call);
    assertEquals(RpcCode.INVALID_ARGUMENT, error.code());
    return error.details().stream()
        .map(FieldViolations.class::cast)
        .flatMap(violations -> violations.getViolationsList().stream())
        .map(FieldViolation::getField)
        .toList();
  }
}
