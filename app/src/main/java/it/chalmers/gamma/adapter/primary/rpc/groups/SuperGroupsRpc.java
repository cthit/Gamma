package it.chalmers.gamma.adapter.primary.rpc.groups;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.directory.SuperGroupTypes;
import it.chalmers.gamma.app.common.PrettyName.PrettyNameValidator;
import it.chalmers.gamma.app.common.TextValue.TextValueValidator;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType.SuperGroupTypeValidator;
import it.chalmers.gamma.app.user.domain.Name.NameValidator;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.SuperGroup;
import it.chalmers.gamma.rpc.v1.SuperGroupAdminDetails;
import it.chalmers.gamma.rpc.v1.SuperGroupFields;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdateSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.UpdateSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.YearbookGroup;
import java.util.Comparator;
import java.util.List;
import java.util.NoSuchElementException;
import java.util.UUID;
import org.springframework.stereotype.Component;

@Component
public class SuperGroupsRpc implements SuperGroupsServiceRpc {

  private final SuperGroupFacade superGroupFacade;
  private final Yearbook yearbook;

  public SuperGroupsRpc(SuperGroupFacade superGroupFacade, Yearbook yearbook) {
    this.superGroupFacade = superGroupFacade;
    this.yearbook = yearbook;
  }

  @Override
  public GetSuperGroupResponse getSuperGroup(GetSuperGroupRequest request) {
    SuperGroupSummary superGroup =
        GroupsSupport.parseId(request.getId())
            .flatMap(this.superGroupFacade::get)
            .orElseThrow(() -> RpcException.notFound("Super group not found"));

    GetSuperGroupResponse.Builder response =
        GetSuperGroupResponse.newBuilder()
            .setSuperGroup(
                SuperGroup.newBuilder()
                    .setId(superGroup.id().toString())
                    .setPrettyName(superGroup.prettyName())
                    .setType(superGroup.type())
                    .setEnDescription(GroupsSupport.nullToEmpty(superGroup.enDescription())));

    this.yearbook.groups(superGroup.id()).stream()
        .sorted(SuperGroupTypes.NEWEST_LAST.reversed())
        .forEach(roster -> {
          var group = roster.group();
          var entry =
              YearbookGroup.newBuilder()
                  .setId(group.id().toString())
                  .setPrettyName(group.prettyName())
                  .setYearsOrName(group.yearsOrName())
                  .setAvatarVersion(group.avatarVersion())
                  .setBannerVersion(group.bannerVersion())
                  .addAllMembers(roster.members().stream().map(GroupsSupport::member).toList());
          if (group.yearStart() != null) entry.setYearStart(group.yearStart());
          if (group.yearEnd() != null) entry.setYearEnd(group.yearEnd());
          response.addGroups(entry);
        });

    if (GroupsSupport.isAdmin()) {
      response.setAdmin(
          SuperGroupAdminDetails.newBuilder()
              .setVersion(superGroup.version())
              .setName(superGroup.name())
              .setSvDescription(GroupsSupport.nullToEmpty(superGroup.svDescription()))
              .addAllTypes(sortedTypes(this.superGroupFacade.getAllTypes())));
    }
    return response.build();
  }

  static List<String> sortedTypes(List<String> types) {
    return types.stream().sorted(Comparator.comparing(String::toLowerCase)).toList();
  }

  @Override
  public CreateSuperGroupResponse createSuperGroup(CreateSuperGroupRequest request) {
    SuperGroupFields fields = checked(request.getSuperGroup());
    try {
      UUID id =
          this.superGroupFacade.createSuperGroup(
              new SuperGroupFacade.NewSuperGroup(
                  fields.getName(),
                  fields.getPrettyName(),
                  fields.getType(),
                  fields.getSvDescription(),
                  fields.getEnDescription()));
      return CreateSuperGroupResponse.newBuilder().setId(id.toString()).build();
    } catch (SuperGroupRepository.SuperGroupAlreadyExistsException
        | SuperGroupRepository.NameAlreadyExistsRuntimeException e) {
      throw RpcException.invalidField("name", "Super group with name already exists");
    } catch (SuperGroupRepository.TypeNotFoundRuntimeException e) {
      throw RpcException.invalidField("type", "Choose a type");
    }
  }

  @Override
  public UpdateSuperGroupResponse updateSuperGroup(UpdateSuperGroupRequest request) {
    UUID id =
        GroupsSupport.parseId(request.getId())
            .orElseThrow(() -> RpcException.notFound("Super group not found"));
    SuperGroupFields fields = checked(request.getSuperGroup());
    try {
      this.superGroupFacade.updateSuperGroup(
          new SuperGroupFacade.UpdateSuperGroup(
              id,
              request.getVersion(),
              fields.getName(),
              fields.getPrettyName(),
              fields.getType(),
              fields.getSvDescription(),
              fields.getEnDescription()));
    } catch (SuperGroupRepository.SuperGroupNotFoundException | NoSuchElementException e) {
      throw RpcException.notFound("Super group not found");
    } catch (SuperGroupRepository.NameAlreadyExistsRuntimeException e) {
      throw RpcException.invalidField("name", "Super group with name already exists");
    } catch (SuperGroupRepository.TypeNotFoundRuntimeException e) {
      throw RpcException.invalidField("type", "Choose a type");
    }
    return UpdateSuperGroupResponse.getDefaultInstance();
  }

  @Override
  public DeleteSuperGroupResponse deleteSuperGroup(DeleteSuperGroupRequest request) {
    UUID id =
        GroupsSupport.parseId(request.getId())
            .orElseThrow(() -> RpcException.notFound("Super group not found"));
    try {
      this.superGroupFacade.deleteSuperGroup(id);
    } catch (SuperGroupFacade.SuperGroupNotFoundException e) {
      throw RpcException.notFound("Super group not found");
    } catch (SuperGroupFacade.SuperGroupIsUsedException e) {
      throw RpcException.failedPrecondition(
          switch (e.usage()) {
            case GROUPS ->
                "The super group has groups. Delete them before deleting the super group.";
            case CLIENT_AUTHORITIES ->
                "Client authorities still use this super group. Remove it from them before"
                    + " deleting the super group.";
            case ONLY_CLIENT_RESTRICTION ->
                "Only members of this super group may sign in to some clients. Without it,"
                    + " everyone could, so delete those clients first.";
          });
    }
    return DeleteSuperGroupResponse.getDefaultInstance();
  }

  /** The fields, trimmed, once they are valid. */
  static SuperGroupFields checked(SuperGroupFields fields) {
    SuperGroupFields trimmed =
        SuperGroupFields.newBuilder()
            .setName(fields.getName().strip())
            .setPrettyName(fields.getPrettyName().strip())
            .setType(fields.getType().strip())
            .setSvDescription(fields.getSvDescription().strip())
            .setEnDescription(fields.getEnDescription().strip())
            .build();
    new FieldErrors()
        .check("name", new NameValidator(), trimmed.getName())
        .check("prettyName", new PrettyNameValidator(), trimmed.getPrettyName())
        .check("svDescription", new TextValueValidator(), trimmed.getSvDescription())
        .check("enDescription", new TextValueValidator(), trimmed.getEnDescription())
        .check("type", new SuperGroupTypeValidator(), trimmed.getType())
        .throwIfAny();
    return trimmed;
  }
}
