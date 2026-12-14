package it.chalmers.gamma.security;

import it.chalmers.gamma.app.throttling.ThrottlingService;
import it.chalmers.gamma.app.user.LinkDeliveryLimit;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

@Component
class ClientLinkLimit implements LinkDeliveryLimit {
  private final ThrottlingService counters;

  ClientLinkLimit(ThrottlingService counters) {
    this.counters = counters;
  }

  @Override
  @Transactional(propagation = Propagation.NEVER)
  public boolean reserve() {
    if (!(RequestContextHolder.getRequestAttributes()
        instanceof ServletRequestAttributes attributes)) return false;
    var address = attributes.getRequest().getRemoteAddr();
    return address != null && !address.isBlank() && counters.canProceed("email:" + address, 5);
  }
}
