package it.chalmers.gamma.signin;

import it.chalmers.gamma.platform.ThrottleCounters;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.DeleteThrottlingKeyRequest;
import it.chalmers.gamma.rpc.v1.DeleteThrottlingKeyResponse;
import it.chalmers.gamma.rpc.v1.ListThrottlingKeysRequest;
import it.chalmers.gamma.rpc.v1.ListThrottlingKeysResponse;
import it.chalmers.gamma.rpc.v1.ThrottlingKey;
import it.chalmers.gamma.rpc.v1.ThrottlingServiceRpc;
import java.util.Comparator;
import java.util.Objects;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
public class ThrottlingRpc implements ThrottlingServiceRpc {

  private final ThrottlingManagementFacade throttlingManagementFacade;

  public ThrottlingRpc(ThrottlingManagementFacade throttlingManagementFacade) {
    this.throttlingManagementFacade = throttlingManagementFacade;
  }

  @Override
  public ListThrottlingKeysResponse listThrottlingKeys(ListThrottlingKeysRequest request) {
    return ListThrottlingKeysResponse.newBuilder()
        .addAllKeys(
            this.throttlingManagementFacade.getAll().stream()
                .sorted(Comparator.comparing(ThrottleCounters.Counter::key))
                .map(keyValue ->
                    ThrottlingKey.newBuilder()
                        .setKey(keyValue.key())
                        .setValue(Objects.requireNonNullElse(keyValue.value(), ""))
                        .build())
                .toList())
        .build();
  }

  @Override
  public DeleteThrottlingKeyResponse deleteThrottlingKey(DeleteThrottlingKeyRequest request) {
    this.throttlingManagementFacade.deleteKey(request.getKey());
    return DeleteThrottlingKeyResponse.getDefaultInstance();
  }
}
