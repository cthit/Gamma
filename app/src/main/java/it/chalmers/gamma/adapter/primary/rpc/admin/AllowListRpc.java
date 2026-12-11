package it.chalmers.gamma.adapter.primary.rpc.admin;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.user.activation.ActivationCodeFacade;
import it.chalmers.gamma.app.user.allowlist.AllowListFacade;
import it.chalmers.gamma.app.user.allowlist.AllowListRepository;
import it.chalmers.gamma.app.user.domain.Cid;
import it.chalmers.gamma.app.validation.FailedValidation;
import it.chalmers.gamma.rpc.v1.AllowCidRequest;
import it.chalmers.gamma.rpc.v1.AllowCidResponse;
import it.chalmers.gamma.rpc.v1.AllowListServiceRpc;
import it.chalmers.gamma.rpc.v1.AllowedCid;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsRequest;
import it.chalmers.gamma.rpc.v1.ListAllowedCidsResponse;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidRequest;
import it.chalmers.gamma.rpc.v1.RemoveAllowedCidResponse;
import java.util.Comparator;
import java.util.Set;
import java.util.stream.Collectors;
import org.springframework.stereotype.Component;

@Component
public class AllowListRpc implements AllowListServiceRpc {

  private final AllowListFacade allowListFacade;
  private final ActivationCodeFacade activationCodeFacade;

  public AllowListRpc(AllowListFacade allowListFacade, ActivationCodeFacade activationCodeFacade) {
    this.allowListFacade = allowListFacade;
    this.activationCodeFacade = activationCodeFacade;
  }

  @Override
  public ListAllowedCidsResponse listAllowedCids(ListAllowedCidsRequest request) {
    Set<String> activated =
        this.activationCodeFacade.getAllUserActivations().stream()
            .map(ActivationCodeFacade.UserActivationDTO::cid)
            .collect(Collectors.toSet());
    return ListAllowedCidsResponse.newBuilder()
        .addAllAllowedCids(
            this.allowListFacade.getAllowList().stream()
                .sorted(Comparator.comparing(String::toLowerCase))
                .map(cid ->
                    AllowedCid.newBuilder()
                        .setCid(cid)
                        .setHasActivationCode(activated.contains(cid))
                        .build())
                .toList())
        .build();
  }

  @Override
  public AllowCidResponse allowCid(AllowCidRequest request) {
    String cid = request.getCid().trim();
    if (new Cid.CidValidator().validate(cid) instanceof FailedValidation failed) {
      throw RpcException.invalidField("cid", failed.message());
    }
    try {
      this.allowListFacade.allow(cid);
    } catch (AllowListRepository.AlreadyAllowedException e) {
      throw RpcException.invalidField("cid", "The cid is already allowed");
    } catch (AllowListFacade.AlreadyAUserException e) {
      throw RpcException.invalidField("cid", "The cid already has an account");
    }
    return AllowCidResponse.getDefaultInstance();
  }

  @Override
  public RemoveAllowedCidResponse removeAllowedCid(RemoveAllowedCidRequest request) {
    try {
      this.allowListFacade.removeFromAllowList(request.getCid());
    } catch (IllegalArgumentException | AllowListRepository.NotOnAllowListException e) {
      // Not on the list anymore, which is what was asked for.
    } catch (AllowListRepository.HasActivationCodeException e) {
      throw RpcException.failedPrecondition(
          "This cid has an activation code. Delete the code on the activation codes page first.");
    }
    return RemoveAllowedCidResponse.getDefaultInstance();
  }
}
