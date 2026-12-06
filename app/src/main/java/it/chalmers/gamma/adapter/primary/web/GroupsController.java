package it.chalmers.gamma.adapter.primary.web;

import static it.chalmers.gamma.adapter.primary.web.WebValidationHelper.validateObject;
import static it.chalmers.gamma.app.common.UUIDValidator.isValidUUID;

import it.chalmers.gamma.app.common.PrettyName.PrettyNameValidator;
import it.chalmers.gamma.app.group.GroupFacade;
import it.chalmers.gamma.app.group.domain.GroupYears;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.image.ImageFacade;
import it.chalmers.gamma.app.post.PostFacade;
import it.chalmers.gamma.app.supergroup.SuperGroupFacade;
import it.chalmers.gamma.app.user.UserFacade;
import it.chalmers.gamma.app.user.domain.Name.NameValidator;
import it.chalmers.gamma.security.authentication.AuthenticationExtractor;
import it.chalmers.gamma.security.authentication.UserAuthentication;
import jakarta.servlet.http.HttpServletResponse;
import java.util.*;
import java.util.stream.Collectors;
import org.springframework.beans.propertyeditors.StringTrimmerEditor;
import org.springframework.data.util.Pair;
import org.springframework.http.CacheControl;
import org.springframework.http.ResponseEntity;
import org.springframework.stereotype.Controller;
import org.springframework.validation.BindingResult;
import org.springframework.validation.FieldError;
import org.springframework.web.bind.WebDataBinder;
import org.springframework.web.bind.annotation.*;
import org.springframework.web.servlet.ModelAndView;

@Controller
public class GroupsController {

  private final GroupFacade groupFacade;
  private final SuperGroupFacade superGroupFacade;
  private final UserFacade userFacade;
  private final PostFacade postFacade;
  private final ImageFacade imageFacade;

  public GroupsController(
      GroupFacade groupFacade,
      SuperGroupFacade superGroupFacade,
      UserFacade userFacade,
      PostFacade postFacade,
      ImageFacade imageFacade) {
    this.groupFacade = groupFacade;
    this.superGroupFacade = superGroupFacade;
    this.userFacade = userFacade;
    this.postFacade = postFacade;
    this.imageFacade = imageFacade;
  }

  @InitBinder
  public void initBinder(WebDataBinder binder) {
    binder.registerCustomEditor(String.class, new StringTrimmerEditor(true));
  }

  /**
   * Groups and super groups on one page: a card per super group with the banner and members of its
   * newest group. Alumni super groups come last, in a smaller grid. {@code ?type=} shows one type.
   */
  @GetMapping("/groups")
  public ModelAndView getGroups(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "type", required = false) String type) {
    ModelAndView mv = new ModelAndView();
    if (htmxRequest) {
      mv.setViewName("groups/page");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "groups/page");
    }

    Map<UUID, List<GroupFacade.GroupWithMembersDTO>> groupsBySuperGroup =
        this.groupFacade.getAllWithMembers().stream()
            .collect(Collectors.groupingBy(group -> group.superGroup().id()));

    List<SuperGroupCard> cards =
        this.superGroupFacade.getAll().stream()
            .filter(superGroup -> type == null || superGroup.type().equals(type))
            .map(superGroup -> {
              List<GroupFacade.GroupWithMembersDTO> groups =
                  groupsBySuperGroup.getOrDefault(superGroup.id(), List.of());
              return new SuperGroupCard(superGroup, SuperGroupCard.newest(groups), groups.size());
            })
            .sorted(
                Comparator.comparingInt((SuperGroupCard card) -> typeRank(card.superGroup().type()))
                    .thenComparing(card -> card.superGroup().prettyName().toLowerCase(Locale.ROOT)))
            .toList();

    mv.addObject(
        "cards", cards.stream().filter(card -> !isAlumni(card.superGroup().type())).toList());
    mv.addObject(
        "alumniCards", cards.stream().filter(card -> isAlumni(card.superGroup().type())).toList());
    mv.addObject(
        "types",
        this.superGroupFacade.getAllTypes().stream()
            .sorted(
                Comparator.comparingInt(GroupsController::typeRank)
                    .thenComparing(t -> t.toLowerCase(Locale.ROOT)))
            .map(t -> new TypeTab(t, typeLabel(t)))
            .toList());
    mv.addObject("type", type);

    return mv;
  }

  /**
   * A super group on the groups page, with its newest group (by when it was created), or null when
   * it has no groups yet.
   */
  public record SuperGroupCard(
      SuperGroupFacade.SuperGroupDTO superGroup,
      GroupFacade.GroupWithMembersDTO latest,
      int groupCount) {

    static GroupFacade.GroupWithMembersDTO newest(List<GroupFacade.GroupWithMembersDTO> groups) {
      return groups.stream().max(NEWEST_LAST).orElse(null);
    }

    /** The people in the newest group, each once, in post order. */
    public List<UserFacade.UserDTO> people() {
      if (latest == null) {
        return List.of();
      }
      Map<UUID, UserFacade.UserDTO> people = new LinkedHashMap<>();
      latest
          .groupMembers()
          .forEach(member -> people.putIfAbsent(member.user().id(), member.user()));
      return List.copyOf(people.values());
    }
  }

  /**
   * Orders groups oldest first: by their first year, then by when they were created. A group
   * without years counts as being from the year it was created, so a group added afterwards for an
   * earlier year still sorts before the newer ones.
   */
  public static final Comparator<GroupFacade.GroupWithMembersDTO> NEWEST_LAST =
      Comparator.comparingInt((GroupFacade.GroupWithMembersDTO group) ->
              GroupFacade.yearOf(group.yearStart(), group.createdAt()))
          .thenComparing(GroupFacade.GroupWithMembersDTO::createdAt);

  public record TypeTab(String type, String label) {}

  private static boolean isAlumni(String type) {
    return "alumni".equalsIgnoreCase(type);
  }

  /** Board first and alumni last; types Gamma doesn't know of go in between. */
  static int typeRank(String type) {
    return switch (type.toLowerCase(Locale.ROOT)) {
      case "board" -> 0;
      case "committee" -> 1;
      case "society" -> 2;
      case "functionaries" -> 3;
      case "alumni" -> 5;
      default -> 4;
    };
  }

  static String typeLabel(String type) {
    return switch (type.toLowerCase(Locale.ROOT)) {
      case "board" -> "Board";
      case "committee" -> "Committees";
      case "society" -> "Societies";
      case "functionaries" -> "Functionaries";
      case "alumni" -> "Alumni";
      default ->
          type.isEmpty() ? type : type.substring(0, 1).toUpperCase(Locale.ROOT) + type.substring(1);
    };
  }

  public record Member(String name, String post, UUID postId, UUID userId) {}

  public static class MyMembershipsForm {

    private MyMembershipsForm() {
      this.postNames = new HashMap<>();
    }

    private Map<String, String> postNames;

    public Map<String, String> getPostNames() {
      return postNames;
    }

    public void setPostNames(Map<String, String> postNames) {
      this.postNames = postNames;
    }
  }

  @GetMapping("/groups/{id}")
  public ModelAndView getGroup(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @PathVariable("id") String groupId) {
    if (!isValidUUID(groupId)) {
      return createGroupNotFound(groupId, htmxRequest);
    }

    Optional<GroupFacade.GroupWithMembersDTO> group =
        this.groupFacade.getWithMembers(UUID.fromString(groupId));

    ModelAndView mv = new ModelAndView();
    if (group.isEmpty()) {
      return createGroupNotFound(groupId, htmxRequest);
    }

    if (htmxRequest) {
      mv.setViewName("group-details/page");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "group-details/page");
    }

    mv.addObject("group", group.get());
    mv.addObject(
        "members",
        group.get().groupMembers().stream()
            .map(groupMember -> {
              String post = groupMember.post().enName();

              if (groupMember.unofficialPostName() != null) {
                post += " - " + groupMember.unofficialPostName();
              }

              return new Member(
                  groupMember.user().nick(),
                  post,
                  groupMember.post().id(),
                  groupMember.user().id());
            })
            .toList());
    UUID id = group.get().id();
    mv.addObject("groupAvatarVersion", this.imageFacade.getGroupAvatarVersion(id));
    mv.addObject("groupBannerVersion", this.imageFacade.getGroupBannerVersion(id));

    boolean canEditImages = false;
    if (AuthenticationExtractor.getAuthentication()
        instanceof UserAuthentication userAuthentication) {
      UUID myUserId = userAuthentication.gammaUser().id().value();

      canEditImages =
          group.get().groupMembers().stream()
              .anyMatch(groupMember -> groupMember.user().id().equals(myUserId));

      List<GroupFacade.GroupMemberDTO> myGroupMembers =
          group.get().groupMembers().stream()
              .filter(groupMember -> groupMember.user().id().equals(myUserId))
              .toList();
      mv.addObject("myMembers", myGroupMembers);

      MyMembershipsForm form = new MyMembershipsForm();

      myGroupMembers.forEach(groupMember -> {
        form.postNames.put(groupMember.post().id().toString(), groupMember.unofficialPostName());
      });

      mv.addObject("myMembershipsForm", form);
    }

    mv.addObject("canEditImages", canEditImages);

    return mv;
  }

  private ModelAndView createGroupNotFound(String groupId, boolean htmxRequest) {
    ModelAndView mv = new ModelAndView();
    if (htmxRequest) {
      mv.setViewName("group-details/not-found");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "group-details/not-found");
    }

    mv.addObject("id", groupId);

    return mv;
  }

  @GetMapping("/groups/{id}/cancel-edit")
  public ModelAndView getCancelEditGroup(
      @RequestHeader(value = "HX-Request", required = true) boolean htmxRequest,
      @PathVariable("id") UUID id) {
    Optional<GroupFacade.GroupWithMembersDTO> group = this.groupFacade.getWithMembers(id);

    if (group.isEmpty()) {
      throw new RuntimeException();
    }

    ModelAndView mv = new ModelAndView();
    mv.setViewName("group-details/page :: group-details-article");

    mv.addObject("group", group.get());
    mv.addObject(
        "members",
        group.get().groupMembers().stream()
            .map(groupMember ->
                new Member(
                    groupMember.user().nick(),
                    " - "
                        + groupMember.post().enName()
                        + " - "
                        + Objects.requireNonNullElse(groupMember.unofficialPostName(), ""),
                    groupMember.post().id(),
                    groupMember.user().id()))
            .toList());

    return mv;
  }

  public static final class GroupForm {

    @ValidatedWith(NameValidator.class)
    private String name;

    @ValidatedWith(PrettyNameValidator.class)
    private String prettyName;

    /** {@link #NO_YEAR}, {@link #ONE_YEAR} or {@link #TWO_YEARS}. */
    private String yearKind = NO_YEAR;

    private Integer yearStart;

    private int version;
    private UUID superGroupId;
    private List<Member> members;

    public GroupForm() {
      this.members = new ArrayList<>();
    }

    public static final String NO_YEAR = "none";
    public static final String ONE_YEAR = "one";
    public static final String TWO_YEARS = "two";

    public GroupForm(
        int version,
        String name,
        String prettyName,
        String yearKind,
        Integer yearStart,
        UUID superGroupId,
        List<Member> members) {
      this.version = version;
      this.name = name;
      this.prettyName = prettyName;
      this.yearKind = yearKind;
      this.yearStart = yearStart;
      this.superGroupId = superGroupId;
      this.members = members;
    }

    static String kindOf(Integer yearStart, Integer yearEnd) {
      if (yearStart == null) {
        return NO_YEAR;
      }
      return yearEnd == null ? ONE_YEAR : TWO_YEARS;
    }

    /** The first year to store, or null when the group has no year. */
    Integer startYear() {
      return NO_YEAR.equals(yearKind) ? null : yearStart;
    }

    /** The second year to store, or null when the group has one year or none. */
    Integer endYear() {
      return TWO_YEARS.equals(yearKind) && yearStart != null ? yearStart + 1 : null;
    }

    public String getYearKind() {
      return yearKind;
    }

    public void setYearKind(String yearKind) {
      this.yearKind = yearKind;
    }

    public Integer getYearStart() {
      return yearStart;
    }

    public void setYearStart(Integer yearStart) {
      this.yearStart = yearStart;
    }

    public int getVersion() {
      return version;
    }

    public void setVersion(int version) {
      this.version = version;
    }

    public String getName() {
      return name;
    }

    public void setName(String name) {
      this.name = name;
    }

    public String getPrettyName() {
      return prettyName;
    }

    public void setPrettyName(String prettyName) {
      this.prettyName = prettyName;
    }

    public UUID getSuperGroupId() {
      return superGroupId;
    }

    public void setSuperGroupId(UUID superGroupId) {
      this.superGroupId = superGroupId;
    }

    public List<Member> getMembers() {
      return members;
    }

    public void setMembers(List<Member> members) {
      this.members = members;
    }

    public static final class Member {
      private UUID userId;
      private UUID postId;

      @ValidatedWith(UnofficialPostName.UnofficialPostNameValidator.class)
      private String unofficialPostName;

      public Member() {}

      public Member(UUID userId, UUID postId, String unofficialPostName) {
        this.userId = userId;
        this.postId = postId;
        this.unofficialPostName = unofficialPostName;
      }

      public UUID getUserId() {
        return userId;
      }

      public void setUserId(UUID userId) {
        this.userId = userId;
      }

      public UUID getPostId() {
        return postId;
      }

      public void setPostId(UUID postId) {
        this.postId = postId;
      }

      public String getUnofficialPostName() {
        return unofficialPostName;
      }

      public void setUnofficialPostName(String unofficialPostName) {
        this.unofficialPostName = unofficialPostName;
      }
    }
  }

  private ModelAndView createGetGroupEdit(UUID id, GroupForm form, BindingResult bindingResult) {
    Optional<GroupFacade.GroupWithMembersDTO> group = this.groupFacade.getWithMembers(id);

    if (group.isEmpty()) {
      throw new RuntimeException();
    }

    ModelAndView mv = new ModelAndView();
    mv.setViewName("group-details/edit-group");

    List<SuperGroupFacade.SuperGroupDTO> superGroups =
        this.superGroupFacade.getAll().stream()
            .sorted(Comparator.comparing(superGroup -> superGroup.prettyName().toLowerCase()))
            .toList();
    List<UserFacade.UserDTO> users = this.userFacade.getAll();
    List<PostFacade.PostDTO> posts = this.postFacade.getAll();

    if (form == null) {
      form =
          new GroupForm(
              group.get().version(),
              group.get().name(),
              group.get().baseName(),
              GroupForm.kindOf(group.get().yearStart(), group.get().yearEnd()),
              group.get().yearStart(),
              group.get().superGroup().id(),
              group.get().groupMembers().stream()
                  .map(groupMember ->
                      new GroupForm.Member(
                          groupMember.user().id(),
                          groupMember.post().id(),
                          groupMember.unofficialPostName()))
                  .toList());
    }

    mv.addObject("form", form);
    mv.addObject("superGroups", superGroups);
    mv.addObject("groupId", group.get().id());
    mv.addObject(
        "posts",
        posts.stream()
            .collect(Collectors.toMap(PostFacade.PostDTO::id, PostFacade.PostDTO::enName)));
    mv.addObject(
        "postKeys",
        posts.stream()
            .sorted(Comparator.comparing(post -> post.enName().toLowerCase()))
            .map(PostFacade.PostDTO::id)
            .toList());

    mv.addObject(
        "users",
        users.stream().collect(Collectors.toMap(UserFacade.UserDTO::id, UserFacade.UserDTO::nick)));
    mv.addObject(
        "userKeys",
        users.stream()
            .sorted(Comparator.comparing(user -> user.nick().toLowerCase()))
            .map(UserFacade.UserDTO::id)
            .toList());

    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }

    return mv;
  }

  private void checkYears(GroupForm form, BindingResult bindingResult) {
    if (!List.of(GroupForm.NO_YEAR, GroupForm.ONE_YEAR, GroupForm.TWO_YEARS)
        .contains(form.yearKind)) {
      form.yearKind = GroupForm.NO_YEAR;
    }
    if (GroupForm.NO_YEAR.equals(form.yearKind) || bindingResult.hasFieldErrors("yearStart")) {
      return;
    }
    if (form.yearStart == null
        || form.yearStart < GroupYears.MIN_YEAR
        || form.yearStart >= GroupYears.MAX_YEAR) {
      bindingResult.addError(
          new FieldError(
              "form",
              "yearStart",
              form.yearStart,
              false,
              null,
              null,
              "Enter a year between " + GroupYears.MIN_YEAR + " and " + (GroupYears.MAX_YEAR - 1)));
    }
  }

  private void checkForDuplicateEntries(GroupForm form, BindingResult bindingResult) {
    Set<Pair<UUID, UUID>> uniquePairs = new HashSet<>();
    for (int i = 0; i < form.getMembers().size(); i++) {
      GroupForm.Member member = form.getMembers().get(i);
      Pair<UUID, UUID> pair = Pair.of(member.getUserId(), member.getPostId());
      if (uniquePairs.contains(pair)) {
        bindingResult.addError(
            new FieldError("form", "members[" + i + "]", "Duplicate user/post entry"));
      } else {
        uniquePairs.add(pair);
      }
    }
  }

  @GetMapping("/groups/{id}/edit")
  public ModelAndView getGroupEdit(
      @RequestHeader(value = "HX-Request", required = true) boolean htmxRequest,
      @PathVariable("id") UUID id) {
    return createGetGroupEdit(id, null, null);
  }

  @PutMapping("/groups/{id}")
  public ModelAndView updateGroup(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @PathVariable("id") UUID id,
      HttpServletResponse response,
      final GroupForm form,
      final BindingResult bindingResult) {

    validateObject(form, bindingResult);

    checkYears(form, bindingResult);
    checkForDuplicateEntries(form, bindingResult);

    if (!bindingResult.hasErrors() && this.groupFacade.groupWithNameAlreadyExists(id, form.name)) {
      bindingResult.addError(
          new FieldError(
              "form", "name", form.name, true, null, null, "Group with name already exists"));
    }

    if (bindingResult.hasErrors()) {
      response.addHeader("HX-Reswap", "outerHTML");
      response.addHeader("HX-Retarget", "closest article");
      return createGetGroupEdit(id, form, bindingResult);
    } else {
      this.groupFacade.update(
          new GroupFacade.UpdateGroup(
              id,
              form.version,
              form.name,
              form.prettyName,
              form.startYear(),
              form.endYear(),
              form.superGroupId));

      this.groupFacade.setMembers(
          id,
          form.members.stream()
              .map(m -> new GroupFacade.ShallowMember(m.userId, m.postId, m.unofficialPostName))
              .toList());

      return new ModelAndView("redirect:/groups/" + id.toString());
    }
  }

  @GetMapping("/groups/new-member")
  public ModelAndView getNewMember(
      @RequestHeader(value = "HX-Request", required = true) boolean htmxRequest) {
    List<UserFacade.UserDTO> users = this.userFacade.getAll();
    List<PostFacade.PostDTO> posts = this.postFacade.getAll();

    ModelAndView mv = new ModelAndView();
    mv.setViewName("group-details/add-member-to-group");

    mv.addObject(
        "posts",
        posts.stream()
            .collect(Collectors.toMap(PostFacade.PostDTO::id, PostFacade.PostDTO::enName)));
    mv.addObject(
        "postKeys",
        posts.stream()
            .sorted(Comparator.comparing(post -> post.enName().toLowerCase()))
            .map(PostFacade.PostDTO::id)
            .toList());

    mv.addObject(
        "users",
        users.stream().collect(Collectors.toMap(UserFacade.UserDTO::id, UserFacade.UserDTO::nick)));
    mv.addObject(
        "userKeys",
        users.stream()
            .sorted(Comparator.comparing(user -> user.nick().toLowerCase()))
            .map(UserFacade.UserDTO::id)
            .toList());

    return mv;
  }

  public ModelAndView createGetCreateGroup(
      boolean htmxRequest, GroupForm form, BindingResult bindingResult) {
    ModelAndView mv = new ModelAndView();

    if (htmxRequest) {
      mv.setViewName("create-group/page");
    } else {
      mv.setViewName("index");
      mv.addObject("page", "create-group/page");
    }

    if (form == null) {
      form = new GroupForm();
    }

    List<UserFacade.UserDTO> users = this.userFacade.getAll();
    List<PostFacade.PostDTO> posts = this.postFacade.getAll();

    mv.addObject("form", form);
    mv.addObject("superGroups", this.superGroupFacade.getAll());
    mv.addObject(
        "users",
        users.stream().collect(Collectors.toMap(UserFacade.UserDTO::id, UserFacade.UserDTO::nick)));
    mv.addObject(
        "posts",
        posts.stream()
            .collect(Collectors.toMap(PostFacade.PostDTO::id, PostFacade.PostDTO::enName)));

    if (bindingResult != null && bindingResult.hasErrors()) {
      mv.addObject(BindingResult.MODEL_KEY_PREFIX + "form", bindingResult);
    }

    return mv;
  }

  /**
   * With {@code ?superGroup=}, the form starts as the next group of that super group: named like
   * the newest group, for this year, or next year when this year's group exists (in 2026: digIT 26,
   * or digIT 27 when digIT 26 exists; RevisIT 26/27, or RevisIT 27/28).
   */
  @GetMapping("/groups/create")
  public ModelAndView getCreateGroup(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @RequestParam(value = "superGroup", required = false) UUID superGroupId) {
    GroupForm form = new GroupForm();
    if (superGroupId != null) {
      form.superGroupId = superGroupId;
      this.groupFacade
          .suggestNext(superGroupId)
          .ifPresent(suggestion -> {
            form.name = suggestion.name();
            form.prettyName = suggestion.prettyName();
            form.yearKind = GroupForm.kindOf(suggestion.yearStart(), suggestion.yearEnd());
            form.yearStart = suggestion.yearStart();
          });
    }
    return createGetCreateGroup(htmxRequest, form, null);
  }

  /**
   * What the create form suggests for a new group in a super group: this year, or next year when
   * this year's group exists. The form asks again when the admin picks another super group.
   */
  @GetMapping("/groups/create/suggestion")
  @ResponseBody
  public ResponseEntity<Suggestion> getCreateGroupSuggestion(
      @RequestParam("superGroup") UUID superGroupId) {
    Suggestion suggestion =
        this.groupFacade
            .suggestNext(superGroupId)
            .map(next ->
                new Suggestion(
                    next.name(),
                    next.prettyName(),
                    GroupForm.kindOf(next.yearStart(), next.yearEnd()),
                    next.yearStart()))
            .orElse(new Suggestion("", "", GroupForm.NO_YEAR, null));
    return ResponseEntity.ok().cacheControl(CacheControl.noStore()).body(suggestion);
  }

  public record Suggestion(String name, String prettyName, String yearKind, Integer yearStart) {}

  @PostMapping("/groups/create")
  public ModelAndView createGroup(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      final GroupForm form,
      final BindingResult bindingResult) {

    validateObject(form, bindingResult);

    checkYears(form, bindingResult);
    checkForDuplicateEntries(form, bindingResult);

    if (!bindingResult.hasErrors()
        && this.groupFacade.groupWithNameAlreadyExists(null, form.name)) {
      bindingResult.addError(
          new FieldError(
              "form", "name", form.name, true, null, null, "Group with name already exists"));
    }

    if (bindingResult.hasErrors()) {
      return createGetCreateGroup(htmxRequest, form, bindingResult);
    }

    UUID groupId =
        this.groupFacade.create(
            new GroupFacade.NewGroup(
                form.name, form.prettyName, form.startYear(), form.endYear(), form.superGroupId));

    this.groupFacade.setMembers(
        groupId,
        form.members.stream()
            .map(m -> new GroupFacade.ShallowMember(m.userId, m.postId, m.unofficialPostName))
            .toList());

    return new ModelAndView("redirect:/groups/" + groupId);
  }

  @DeleteMapping("/groups/{groupId}")
  public ModelAndView deleteGroup(
      @RequestHeader(value = "HX-Request", required = false) boolean htmxRequest,
      @PathVariable("groupId") UUID groupId) {
    this.groupFacade.delete(groupId);

    return new ModelAndView("redirect:/groups");
  }

  @PutMapping("/groups/{groupId}/my-posts")
  public ModelAndView updateUnofficialPostNames(
      @PathVariable("groupId") UUID groupId,
      MyMembershipsForm myMembershipsForm,
      @RequestParam(value = "back", required = false) String back) {
    if (AuthenticationExtractor.getAuthentication()
        instanceof UserAuthentication userAuthentication) {
      UUID myUserId = userAuthentication.gammaUser().id().value();

      myMembershipsForm.postNames.forEach((postId, newUnofficialPostName) -> {
        groupFacade.changeUnofficialPostName(
            groupId, UUID.fromString(postId), myUserId, newUnofficialPostName);
      });
    }

    // Home lets you rename your posts too; send you back there, not to the group.
    if ("home".equals(back)) {
      return new ModelAndView("redirect:/");
    }

    return new ModelAndView("redirect:/groups/" + groupId);
  }
}
