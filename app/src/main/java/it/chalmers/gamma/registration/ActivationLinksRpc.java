package it.chalmers.gamma.registration;

import it.chalmers.gamma.people.Cid;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.ActivationCode;
import it.chalmers.gamma.rpc.v1.ActivationCodeServiceRpc;
import it.chalmers.gamma.rpc.v1.DeleteActivationCodeRequest;
import it.chalmers.gamma.rpc.v1.DeleteActivationCodeResponse;
import it.chalmers.gamma.rpc.v1.ListActivationCodesRequest;
import it.chalmers.gamma.rpc.v1.ListActivationCodesResponse;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
class ActivationLinksRpc implements ActivationCodeServiceRpc {

  private final ActivationLinks links;

  ActivationLinksRpc(ActivationLinks links) {
    this.links = links;
  }

  @Override
  public ListActivationCodesResponse listActivationCodes(ListActivationCodesRequest request) {
    return ListActivationCodesResponse.newBuilder()
        .addAllActivationCodes(
            this.links.list().stream()
                .map(issued ->
                    ActivationCode.newBuilder()
                        .setCid(issued.cid())
                        .setCreatedAt(issued.at().toString())
                        .build())
                .toList())
        .build();
  }

  @Override
  public DeleteActivationCodeResponse deleteActivationCode(DeleteActivationCodeRequest request) {
    if (Cid.RULE.problemWith(request.getCid()) != null) {
      throw Refusal.notFound("There is no activation code for this cid.");
    }
    this.links.delete(new Cid(request.getCid()));
    return DeleteActivationCodeResponse.getDefaultInstance();
  }
}
