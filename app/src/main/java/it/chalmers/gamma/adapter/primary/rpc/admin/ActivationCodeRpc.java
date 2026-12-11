package it.chalmers.gamma.adapter.primary.rpc.admin;

import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.app.user.activation.ActivationCodeFacade;
import it.chalmers.gamma.app.user.activation.domain.UserActivationRepository;
import it.chalmers.gamma.rpc.v1.ActivationCode;
import it.chalmers.gamma.rpc.v1.ActivationCodeServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteActivationCodeRequest;
import it.chalmers.gamma.rpc.v1.DeleteActivationCodeResponse;
import it.chalmers.gamma.rpc.v1.ListActivationCodesRequest;
import it.chalmers.gamma.rpc.v1.ListActivationCodesResponse;
import org.springframework.stereotype.Component;

@Component
public class ActivationCodeRpc implements ActivationCodeServiceRpc {

  private final ActivationCodeFacade activationCodeFacade;

  public ActivationCodeRpc(ActivationCodeFacade activationCodeFacade) {
    this.activationCodeFacade = activationCodeFacade;
  }

  @Override
  public ListActivationCodesResponse listActivationCodes(ListActivationCodesRequest request) {
    return ListActivationCodesResponse.newBuilder()
        .addAllActivationCodes(
            this.activationCodeFacade.getAllUserActivations().stream()
                .map(code ->
                    ActivationCode.newBuilder()
                        .setCid(code.cid())
                        .setCreatedAt(code.createdAt().toString())
                        .build())
                .toList())
        .build();
  }

  @Override
  public DeleteActivationCodeResponse deleteActivationCode(DeleteActivationCodeRequest request) {
    try {
      this.activationCodeFacade.removeUserActivation(request.getCid());
    } catch (IllegalArgumentException | UserActivationRepository.CidNotActivatedException e) {
      throw RpcException.notFound("There is no activation code for this cid.");
    }
    return DeleteActivationCodeResponse.getDefaultInstance();
  }
}
