package it.chalmers.gamma.mail;

import it.chalmers.gamma.platform.DailyCounters;
import org.springframework.stereotype.Component;
import org.springframework.transaction.annotation.Propagation;
import org.springframework.transaction.annotation.Transactional;
import org.springframework.web.context.request.RequestContextHolder;
import org.springframework.web.context.request.ServletRequestAttributes;

/** Limits how many links one network address can have mailed in a day, to anyone. */
@Component
public class LinkMailLimit {

  private static final int MAX_PER_DAY = 5;

  private final DailyCounters counters;

  LinkMailLimit(DailyCounters counters) {
    this.counters = counters;
  }

  /** Counts this link. Never in a transaction, which could end without the link being mailed. */
  @Transactional(propagation = Propagation.NEVER)
  public boolean countLink() {
    if (!(RequestContextHolder.getRequestAttributes()
        instanceof ServletRequestAttributes attributes)) return false;
    var address = attributes.getRequest().getRemoteAddr();
    return address != null
        && !address.isBlank()
        && this.counters.countUpTo(MAX_PER_DAY, "email:" + address);
  }
}
