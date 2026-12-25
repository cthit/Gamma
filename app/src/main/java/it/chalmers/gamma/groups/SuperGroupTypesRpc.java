package it.chalmers.gamma.groups;

import it.chalmers.gamma.groups.SuperGroupType.SuperGroupTypeValidator;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.FieldErrors;
import it.chalmers.gamma.platform.rpc.RpcException;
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
import java.util.List;
import org.springframework.stereotype.Component;

@Component
@Allow(Who.ADMIN)
public class SuperGroupTypesRpc implements SuperGroupTypesServiceRpc {

  private final SuperGroupFacade superGroupFacade;

  public SuperGroupTypesRpc(SuperGroupFacade superGroupFacade) {
    this.superGroupFacade = superGroupFacade;
  }

  @Override
  public ListSuperGroupTypesResponse listSuperGroupTypes(ListSuperGroupTypesRequest request) {
    GroupsSupport.requireAdmin();
    return ListSuperGroupTypesResponse.newBuilder()
        .addAllTypes(SuperGroupsRpc.sortedTypes(this.superGroupFacade.getAllTypes()))
        .build();
  }

  @Override
  public GetSuperGroupTypeResponse getSuperGroupType(GetSuperGroupTypeRequest request) {
    String type = request.getType();
    List<SuperGroupSummary> superGroups;
    try {
      superGroups = this.superGroupFacade.getAllSuperGroupsByType(type);
    } catch (SuperGroupRepository.TypeNotFoundRuntimeException | IllegalArgumentException e) {
      throw RpcException.notFound("Super group type not found");
    }
    return GetSuperGroupTypeResponse.newBuilder()
        .setType(type)
        .addAllSuperGroups(superGroups.stream().map(GroupsSupport::superGroupRef).toList())
        .build();
  }

  @Override
  public CreateSuperGroupTypeResponse createSuperGroupType(CreateSuperGroupTypeRequest request) {
    String type = request.getType().strip();
    new FieldErrors().check("type", new SuperGroupTypeValidator(), type).throwIfAny();
    try {
      this.superGroupFacade.addType(type);
    } catch (SuperGroupTypeRepository.SuperGroupTypeAlreadyExistsException e) {
      throw RpcException.invalidField("type", "Type already exist");
    }
    return CreateSuperGroupTypeResponse.getDefaultInstance();
  }

  @Override
  public DeleteSuperGroupTypeResponse deleteSuperGroupType(DeleteSuperGroupTypeRequest request) {
    try {
      this.superGroupFacade.removeType(request.getType());
    } catch (SuperGroupTypeRepository.SuperGroupTypeNotFoundException
        | IllegalArgumentException e) {
      throw RpcException.notFound("Super group type not found");
    } catch (SuperGroupTypeRepository.SuperGroupTypeHasUsagesException e) {
      throw RpcException.failedPrecondition(
          switch (e.usage()) {
            case SUPER_GROUPS ->
                "Super groups still have this type. Change their type before deleting it.";
            case API_KEYS ->
                "API keys still use this type. Remove it from their settings before deleting it.";
          });
    }
    return DeleteSuperGroupTypeResponse.getDefaultInstance();
  }
}
