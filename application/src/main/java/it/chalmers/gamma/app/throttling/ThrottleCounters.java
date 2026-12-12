package it.chalmers.gamma.app.throttling;

import java.util.List;

public interface ThrottleCounters {
  record Counter(String key, String value) {}

  List<Counter> getAll();

  long count(String key);

  void uncount(String key);

  void reset(String key);
}
