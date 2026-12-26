package it.chalmers.gamma.groups;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.platform.FieldErrors;
import it.chalmers.gamma.platform.Id;
import it.chalmers.gamma.platform.Refusal;
import it.chalmers.gamma.platform.Rule;
import it.chalmers.gamma.platform.Text;
import it.chalmers.gamma.platform.rpc.Allow;
import it.chalmers.gamma.platform.rpc.Who;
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
import it.chalmers.gamma.rpc.v1.SuperGroupRef;
import it.chalmers.gamma.rpc.v1.SuperGroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.UpdateSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.UpdateSuperGroupResponse;
import it.chalmers.gamma.rpc.v1.YearbookGroup;
import org.springframework.stereotype.Component;

@Component
public class SuperGroupsRpc implements SuperGroupsServiceRpc {

  private final SuperGroups superGroups;
  private final SuperGroupTypeList types;
  private final Yearbook yearbook;
  private final AlumniLinks alumniLinks;

  SuperGroupsRpc(
      SuperGroups superGroups,
      SuperGroupTypeList types,
      Yearbook yearbook,
      AlumniLinks alumniLinks) {
    this.superGroups = superGroups;
    this.types = types;
    this.yearbook = yearbook;
    this.alumniLinks = alumniLinks;
  }

  static SuperGroupRef ref(SuperGroupSummary superGroup) {
    return SuperGroupRef.newBuilder()
        .setId(superGroup.id().toString())
        .setPrettyName(superGroup.prettyName())
        .setType(superGroup.type())
        .build();
  }

  @Override
  @Allow(Who.MEMBER)
  public GetSuperGroupResponse getSuperGroup(GetSuperGroupRequest request) {
    var superGroup = this.superGroups.get(SuperGroups.id(request.getId()));
    var edition = this.yearbook.edition(superGroup.id());
    var response =
        GetSuperGroupResponse.newBuilder()
            .setSuperGroup(
                SuperGroup.newBuilder()
                    .setId(superGroup.id().toString())
                    .setPrettyName(superGroup.prettyName())
                    .setType(superGroup.type())
                    .setEnDescription(nullToEmpty(superGroup.enDescription())))
            .addAllGroups(edition.groups().stream().map(SuperGroupsRpc::term).toList());
    edition.alumniOf().map(SuperGroupsRpc::ref).ifPresent(response::setAlumniOf);
    for (var archive : edition.alumni()) {
      response.addAlumni(
          AlumniYearbook.newBuilder()
              .setSuperGroup(ref(archive.owner()))
              .addAllGroups(archive.groups().stream().map(SuperGroupsRpc::term).toList()));
    }
    if (Caller.isAdmin()) {
      response.setAdmin(
          SuperGroupAdminDetails.newBuilder()
              .setVersion(superGroup.version())
              .setName(superGroup.name())
              .setSvDescription(nullToEmpty(superGroup.svDescription()))
              .addAllTypes(this.types.list()));
    }
    return response.build();
  }

  private static YearbookGroup term(Yearbook.Term term) {
    var group = term.roster().group();
    var entry =
        YearbookGroup.newBuilder()
            .setPosition(term.position())
            .setId(group.id().toString())
            .setPrettyName(group.prettyName())
            .setYearsOrName(group.yearsOrName())
            .setAvatarVersion(group.avatarVersion())
            .setBannerVersion(group.bannerVersion())
            .addAllMembers(term.roster().members().stream().map(GroupsRpc::member).toList());
    if (group.yearStart() != null) entry.setYearStart(group.yearStart());
    if (group.yearEnd() != null) entry.setYearEnd(group.yearEnd());
    return entry.build();
  }

  @Override
  @Allow(Who.ADMIN)
  public CreateSuperGroupResponse createSuperGroup(CreateSuperGroupRequest request) {
    var id = SuperGroupId.generate();
    this.superGroups.create(id, details(request.getSuperGroup()));
    return CreateSuperGroupResponse.newBuilder().setId(id.value().toString()).build();
  }

  @Override
  @Allow(Who.ADMIN)
  public UpdateSuperGroupResponse updateSuperGroup(UpdateSuperGroupRequest request) {
    this.superGroups.change(
        SuperGroups.id(request.getId()), request.getVersion(), details(request.getSuperGroup()));
    return UpdateSuperGroupResponse.getDefaultInstance();
  }

  private static SuperGroups.Details details(SuperGroupFields fields) {
    String name = fields.getName().strip();
    String prettyName = fields.getPrettyName().strip();
    String type = fields.getType().strip();
    var description =
        new Text(fields.getSvDescription().strip(), fields.getEnDescription().strip());
    new FieldErrors()
        .check("name", Groups.NAME, name)
        .check("prettyName", Rule.PRETTY_NAME, prettyName)
        .check("svDescription", Rule.TEXT, description.sv())
        .check("enDescription", Rule.TEXT, description.en())
        .check("type", SuperGroupTypeList.NAME, type)
        .throwIfAny();
    return new SuperGroups.Details(name, prettyName, type, description, alumniOf(fields, type));
  }

  private static SuperGroups.Link alumniOf(SuperGroupFields fields, String type) {
    if (!fields.hasAlumniOf()) return new SuperGroups.Link.Keep();
    if (fields.getAlumniOf().isBlank()) return new SuperGroups.Link.Remove();
    if (!SuperGroupTypes.isAlumni(type)) throw SuperGroups.invalidAlumniOf();
    return new SuperGroups.Link.To(alumniOrCurrent(fields.getAlumniOf().strip()));
  }

  private static SuperGroupId alumniOrCurrent(String id) {
    return new SuperGroupId(Id.parse(id, SuperGroups::invalidAlumniOf));
  }

  @Override
  @Allow(Who.ADMIN)
  public DeleteSuperGroupResponse deleteSuperGroup(DeleteSuperGroupRequest request) {
    this.superGroups.delete(SuperGroups.id(request.getId()));
    return DeleteSuperGroupResponse.getDefaultInstance();
  }

  @Override
  @Allow(Who.ADMIN)
  public ListAlumniLinksResponse listAlumniLinks(ListAlumniLinksRequest request) {
    var response = ListAlumniLinksResponse.newBuilder();
    for (var entry : this.alumniLinks.list()) {
      var link = AlumniLink.newBuilder().setAlumni(group(entry.alumni()));
      switch (entry.status()) {
        case AlumniLinks.Separate() -> {}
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
        .setPrettyName(group.prettyName())
        .setVersion(group.version())
        .build();
  }

  @Override
  @Allow(Who.ADMIN)
  public ReviewAlumniSuggestionResponse reviewAlumniSuggestion(
      ReviewAlumniSuggestionRequest request) {
    var decision =
        switch (request.getDecision()) {
          case ALUMNI_DECISION_CONNECT -> AlumniLinks.Decision.CONNECT;
          case ALUMNI_DECISION_KEEP_SEPARATE -> AlumniLinks.Decision.KEEP_SEPARATE;
          case ALUMNI_DECISION_UNSPECIFIED, UNRECOGNIZED ->
              throw Refusal.field("decision", "Choose how to handle the suggestion.");
        };
    this.alumniLinks.decide(
        decision,
        new AlumniLinks.Loaded(alumniOrCurrent(request.getAlumniId()), request.getVersion()),
        new AlumniLinks.Loaded(
            alumniOrCurrent(request.getCurrentId()), request.getCurrentVersion()));
    return ReviewAlumniSuggestionResponse.getDefaultInstance();
  }

  private static String nullToEmpty(String value) {
    return value == null ? "" : value;
  }
}
