package it.chalmers.gamma.registration;

import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.AllowCidRequest;
import it.chalmers.gamma.rpc.v1.AllowCidResponse;
import it.chalmers.gamma.rpc.v1.AllowListServiceRpc;
import it.chalmers.gamma.rpc.v1.AllowedCid;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsRequest;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsResponse;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidRequest;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidResponse;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
public class AllowListRpc implements AllowListServiceRpc {

  private final AllowList allowList;

  AllowListRpc(AllowList allowList) {
    this.allowList = allowList;
  }

  @Override
  public ListAllowedCidsResponse listAllowedCids(ListAllowedCidsRequest request) {
    return ListAllowedCidsResponse.newBuilder()
        .addAllAllowedCids(
            this.allowList.list().stream()
                .map(allowed ->
                    AllowedCid.newBuilder()
                        .setCid(allowed.cid())
                        .setHasActivationCode(allowed.hasActivationCode())
                        .build())
                .toList())
        .build();
  }

  @Override
  public AllowCidResponse allowCid(AllowCidRequest request) {
    String cid = request.getCid().trim();
    new FieldErrors().check("cid", Cid.RULE, cid).throwIfAny();
    this.allowList.add(new Cid(cid));
    return AllowCidResponse.getDefaultInstance();
  }

  @Override
  public RemoveAllowedCidResponse removeAllowedCid(RemoveAllowedCidRequest request) {
    this.allowList.remove(request.getCid());
    return RemoveAllowedCidResponse.getDefaultInstance();
  }
}
