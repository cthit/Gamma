package it.chalmers.gamma.security;

import static org.junit.jupiter.api.Assertions.*;

import it.chalmers.gamma.app.throttling.ThrottlingService;
import java.util.ArrayList;
import java.util.List;
import org.junit.jupiter.api.AfterEach;
import org.junit.jupiter.api.Test;
import org.springframework.mock.web.MockHttpServletRequest;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

class ClientLinkLimitTest {
  @AfterEach
  void clearRequest() {
    RequestContextHolder.resetRequestAttributes();
  }

  @Test
  void reservationRequiresARequestAndCountsAttemptsAgainstItsAddress() {
    var keys = new ArrayList<String>();
    var limit =
        new ClientLinkLimit(
            new ThrottlingService(null) {
              @Override
              public boolean canProceed(String key, int maxPerDay) {
                assertEquals(5, maxPerDay);
                keys.add(key);
                return keys.size() == 1;
              }
            });
    assertFalse(limit.reserve());
    var request = new MockHttpServletRequest();
    request.setRemoteAddr("192.0.2.1");
    RequestContextHolder.setRequestAttributes(new ServletRequestAttributes(request));
    assertTrue(limit.reserve());
    assertFalse(limit.reserve());
    assertEquals(List.of("email:192.0.2.1", "email:192.0.2.1"), keys);
  }
}
