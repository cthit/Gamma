package it.chalmers.gamma.app.throttling;

import org.springframework.stereotype.Service;

@Service
public class ThrottlingService {
  private final ThrottleCounters counters;

  public ThrottlingService(ThrottleCounters counters) {
    this.counters = counters;
  }

  public boolean canProceed(String key, int maxPerDay) {
    return count(key) <= maxPerDay;
  }

  public long count(String key) {
    return counters.count(key);
  }

  public void uncount(String key) {
    counters.uncount(key);
  }

  public void reset(String key) {
    counters.reset(key);
  }
}
