package it.chalmers.gamma.app.throttling;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;

import it.chalmers.gamma.app.authentication.AccessGuard;
import java.util.List;
import org.springframework.stereotype.Service;

@Service
public class ThrottlingManagementFacade {

  private final AccessGuard accessGuard;
  private final ThrottleCounters counters;

  public ThrottlingManagementFacade(AccessGuard accessGuard, ThrottleCounters counters) {
    this.accessGuard = accessGuard;
    this.counters = counters;
  }

  public List<ThrottleCounters.Counter> getAll() {
    this.accessGuard.require(isAdmin());
    return counters.getAll();
  }

  public void deleteKey(String key) {
    this.accessGuard.require(isAdmin());

    counters.reset(key);
  }
}
