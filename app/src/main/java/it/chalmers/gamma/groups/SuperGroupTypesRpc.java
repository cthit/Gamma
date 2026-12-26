package it.chalmers.gamma.groups;

import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupTypeResponse;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupTypeResponse;
import it.chalmers.gamma.rpc.v1.GetSuperGroupTypeRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupTypeResponse;
import it.chalmers.gamma.rpc.v1.ListSuperGroupTypesRequest;
import it.chalmers.gamma.rpc.v1.ListSuperGroupTypesResponse;
import it.chalmers.gamma.rpc.v1.SuperGroupTypesServiceRpc;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
public class SuperGroupTypesRpc implements SuperGroupTypesServiceRpc {

  private final SuperGroupTypeList types;
  private final SuperGroups superGroups;

  SuperGroupTypesRpc(SuperGroupTypeList types, SuperGroups superGroups) {
    this.types = types;
    this.superGroups = superGroups;
  }

  @Override
  public ListSuperGroupTypesResponse listSuperGroupTypes(ListSuperGroupTypesRequest request) {
    return ListSuperGroupTypesResponse.newBuilder().addAllTypes(this.types.list()).build();
  }

  @Override
  public GetSuperGroupTypeResponse getSuperGroupType(GetSuperGroupTypeRequest request) {
    return GetSuperGroupTypeResponse.newBuilder()
        .setType(request.getType())
        .addAllSuperGroups(
            this.superGroups.ofType(request.getType()).stream().map(SuperGroupsRpc::ref).toList())
        .build();
  }

  @Override
  public CreateSuperGroupTypeResponse createSuperGroupType(CreateSuperGroupTypeRequest request) {
    String type = request.getType().strip();
    new FieldErrors().check("type", SuperGroupTypeList.NAME, type).throwIfAny();
    this.types.add(type);
    return CreateSuperGroupTypeResponse.getDefaultInstance();
  }

  @Override
  public DeleteSuperGroupTypeResponse deleteSuperGroupType(DeleteSuperGroupTypeRequest request) {
    this.types.delete(request.getType());
    return DeleteSuperGroupTypeResponse.getDefaultInstance();
  }
}
