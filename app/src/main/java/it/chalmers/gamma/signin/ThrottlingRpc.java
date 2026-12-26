package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.DailyCounters;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.DeleteThrottlingKeyRequest;
import it.chalmers.gamma.rpc.v1.DeleteThrottlingKeyResponse;
import it.chalmers.gamma.rpc.v1.ListThrottlingKeysRequest;
import it.chalmers.gamma.rpc.v1.ListThrottlingKeysResponse;
import it.chalmers.gamma.rpc.v1.ThrottlingKey;
import it.chalmers.gamma.rpc.v1.ThrottlingServiceRpc;
import java.util.Comparator;
import org.springframework.stereotype.Component;

/** Lets administrators see who has reached a daily limit, and take it back. */
@Component
@Allow(Who.ADMIN)
class ThrottlingRpc implements ThrottlingServiceRpc {

  private final DailyCounters counters;

  ThrottlingRpc(DailyCounters counters) {
    this.counters = counters;
  }

  @Override
  public ListThrottlingKeysResponse listThrottlingKeys(ListThrottlingKeysRequest request) {
    return ListThrottlingKeysResponse.newBuilder()
        .addAllKeys(
            this.counters.list().stream()
                .sorted(Comparator.comparing(DailyCounters.Counter::key))
                .map(counter ->
                    ThrottlingKey.newBuilder()
                        .setKey(counter.key())
                        .setValue(counter.value())
                        .build())
                .toList())
        .build();
  }

  @Override
  public DeleteThrottlingKeyResponse deleteThrottlingKey(DeleteThrottlingKeyRequest request) {
    this.counters.reset(request.getKey());
    return DeleteThrottlingKeyResponse.getDefaultInstance();
  }
}
