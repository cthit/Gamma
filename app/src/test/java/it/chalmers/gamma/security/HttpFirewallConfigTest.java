package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.assertEquals;
import static org.junit.jupiter.api.Assertions.assertThrows;

import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.security.web.firewall.HttpFirewall;
import org.springframework.security.web.firewall.RequestRejectedException;

/**
 * A sign-in with a NUL character in its username looked the user up with it, which PostgreSQL
 * refuses, and logged an internal error. Such a request is turned away as a bad request instead.
 */
class HttpFirewallConfigTest {

  private final HttpFirewall firewall = new HttpFirewallConfig().httpFirewall();

  @Test
  void aParameterThatCantBeStoredIsRejected() {
    for (String value : new String[] {"a\0b", "a\uD800b"}) {
      MockHttpServletRequest request = new MockHttpServletRequest("POST", "/login");
      request.addParameter("username", value);
      var firewalled = this.firewall.getFirewalledRequest(request);

      assertThrows(RequestRejectedException.class, () -> firewalled.getParameter("username"));
      assertThrows(RequestRejectedException.class, firewalled::getParameterMap);
    }
  }

  @Test
  void anyOtherParameterIsLetThrough() {
    MockHttpServletRequest request = new MockHttpServletRequest("POST", "/login");
    request.addParameter("username", "räksmörgås 🐟");

    assertEquals(
        "räksmörgås 🐟", this.firewall.getFirewalledRequest(request).getParameter("username"));
  }
}
