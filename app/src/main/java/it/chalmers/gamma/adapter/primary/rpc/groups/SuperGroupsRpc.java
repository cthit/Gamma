package it.chalmers.gamma.adapter.primary.rpc.groups;

import it.chalmers.gamma.adapter.primary.rpc.FieldErrors;
import it.chalmers.gamma.adapter.primary.rpc.RpcException;
import it.chalmers.gamma.adapter.primary.rpc.directory.SuperGroupTypes;
import it.chalmers.gamma.app.common.PrettyName.PrettyNameValidator;
import it.chalmers.gamma.app.common.TextValue.TextValueValidator;
import it.chalmers.gamma.app.directory.SuperGroupSummary;
import it.chalmers.gamma.app.directory.Yearbook;
import it.chalmers.gamma.app.supergroup.AlumniLinks;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade.AlumniEdit;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup.InvalidAlumniLinkException;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType.SuperGroupTypeValidator;
import it.chalmers.gamma.app.user.domain.Name.NameValidator;
import it.chalmers.gamma.rpc.v1.AlumniLink;
import it.chalmers.gamma.rpc.v1.AlumniLinkGroup;
import it.chalmers.gamma.rpc.v1.AlumniSuggestion;
import it.chalmers.gamma.rpc.v1.AlumniYearbook;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.DeleteSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.ListAlumniLinksRequest;
import it.chalmers.gamma.rpc.v1.ListAlumniLinksResponse;
import it.chalmers.gamma.rpc.v1.ReviewAlumniSuggestionRequest;
import it.chalmers.gamma.rpc.v1.ReviewAlumniSuggestionResponse;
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
  private final AlumniLinks alumniLinks;

  public SuperGroupsRpc(
      SuperGroupFacade superGroupFacade, Yearbook yearbook, AlumniLinks alumniLinks) {
    this.superGroupFacade = superGroupFacade;
    this.yearbook = yearbook;
    this.alumniLinks = alumniLinks;
  }

  @Override
  public ListAlumniLinksResponse listAlumniLinks(ListAlumniLinksRequest request) {
    GroupsSupport.requireAdmin();
    var response = ListAlumniLinksResponse.newBuilder();
    for (var entry : alumniLinks.list()) {
      var link = AlumniLink.newBuilder().setAlumni(group(entry.alumni()));
      switch (entry.status()) {
        case AlumniLinks.Separate ignored -> {}
        case AlumniLinks.Linked(var current) -> link.setLinked(group(current));
        case AlumniLinks.Suggestion suggestion ->
            link.setSuggestion(
                AlumniSuggestion.newBuilder()
                    .setCurrent(group(suggestion.current()))
                    .setTerms(suggestion.terms())
                    .setFirstYear(suggestion.firstYear())
                    .setLastYear(suggestion.lastYear())
                    .addAllNames(suggestion.names())
                    .setDismissed(suggestion.dismissed()));
      }
      response.addLinks(link);
    }
    return response.build();
  }

  private static AlumniLinkGroup group(AlumniLinks.Group group) {
    return AlumniLinkGroup.newBuilder()
        .setId(group.id().value().toString())
        .setPrettyName(group.name())
        .setVersion(group.version())
        .build();
  }

  @Override
  public ReviewAlumniSuggestionResponse reviewAlumniSuggestion(
      ReviewAlumniSuggestionRequest request) {
    GroupsSupport.requireAdmin();
    var decision =
        switch (request.getDecision()) {
          case ALUMNI_DECISION_CONNECT -> AlumniLinks.Decision.CONNECT;
          case ALUMNI_DECISION_KEEP_SEPARATE -> AlumniLinks.Decision.KEEP_SEPARATE;
          case ALUMNI_DECISION_UNSPECIFIED, UNRECOGNIZED ->
              throw RpcException.invalidField("decision", "Choose how to handle the suggestion.");
        };
    var alumni =
        GroupsSupport.parseId(request.getAlumniId()).orElseThrow(SuperGroupsRpc::invalidAlumni);
    var current =
        GroupsSupport.parseId(request.getCurrentId()).orElseThrow(SuperGroupsRpc::invalidAlumni);
    alumniLinks.review(
        new AlumniLinks.Review(
            new SuperGroupId(alumni),
            request.getVersion(),
            new SuperGroupId(current),
            request.getCurrentVersion(),
            decision));
    return ReviewAlumniSuggestionResponse.getDefaultInstance();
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

    var edition = yearbook.edition(superGroup.id());
    edition.alumniOf().map(GroupsSupport::superGroupRef).ifPresent(response::setAlumniOf);
    response.addAllGroups(edition.groups().stream().map(SuperGroupsRpc::term).toList());
    for (var archive : edition.alumni()) {
      response.addAlumni(
          AlumniYearbook.newBuilder()
              .setSuperGroup(GroupsSupport.superGroupRef(archive.owner()))
              .addAllGroups(archive.groups().stream().map(SuperGroupsRpc::term).toList()));
    }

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

  private static YearbookGroup term(Yearbook.Term term) {
    var roster = term.roster();
    var group = roster.group();
    var entry =
        YearbookGroup.newBuilder()
            .setPosition(term.position())
            .setId(group.id().toString())
            .setPrettyName(group.prettyName())
            .setYearsOrName(group.yearsOrName())
            .setAvatarVersion(group.avatarVersion())
            .setBannerVersion(group.bannerVersion())
            .addAllMembers(roster.members().stream().map(GroupsSupport::member).toList());
    if (group.yearStart() != null) entry.setYearStart(group.yearStart());
    if (group.yearEnd() != null) entry.setYearEnd(group.yearEnd());
    return entry.build();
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
                  fields.getEnDescription(),
                  alumniChange(fields)));
      return CreateSuperGroupResponse.newBuilder().setId(id.toString()).build();
    } catch (SuperGroupRepository.SuperGroupAlreadyExistsException
        | SuperGroupRepository.NameAlreadyExistsRuntimeException e) {
      throw RpcException.invalidField("name", "Super group with name already exists");
    } catch (InvalidAlumniLinkException e) {
      throw invalidAlumni();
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
              fields.getEnDescription(),
              alumniChange(fields)));
    } catch (SuperGroupRepository.SuperGroupNotFoundException | NoSuchElementException e) {
      throw RpcException.notFound("Super group not found");
    } catch (SuperGroupRepository.NameAlreadyExistsRuntimeException e) {
      throw RpcException.invalidField("name", "Super group with name already exists");
    } catch (InvalidAlumniLinkException e) {
      throw invalidAlumni();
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

  private static RpcException invalidAlumni() {
    return RpcException.invalidField(
        "alumniOf", "Choose an existing group outside Alumni or remove the link.");
  }

  static AlumniEdit alumniChange(SuperGroupFields fields) {
    if (!fields.hasAlumniOf()) return new AlumniEdit.Keep();
    if (fields.getAlumniOf().isBlank()) return new AlumniEdit.Clear();
    if (!SuperGroupTypes.isAlumni(fields.getType())) throw invalidAlumni();
    var id =
        GroupsSupport.parseId(fields.getAlumniOf().strip())
            .orElseThrow(SuperGroupsRpc::invalidAlumni);
    return new AlumniEdit.Link(new SuperGroupId(id));
  }

  static SuperGroupFields checked(SuperGroupFields fields) {
    SuperGroupFields trimmed =
        fields.toBuilder()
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
