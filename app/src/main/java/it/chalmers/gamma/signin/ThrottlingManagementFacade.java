package it.chalmers.gamma.signin;

import static it.chalmers.gamma.access.AccessGuard.isAdmin;

import it.chalmers.gamma.access.AccessGuard;
import it.chalmers.gamma.platform.ThrottleCounters;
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
