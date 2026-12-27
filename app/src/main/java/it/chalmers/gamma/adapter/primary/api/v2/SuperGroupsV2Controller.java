package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.Group;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.SuperGroup;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.SuperGroupMember;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.SuperGroupTree;
import it.chalmers.gamma.app.directory.ApiDirectory;
import java.util.List;
import java.util.UUID;
import org.springframework.http.HttpStatus;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.PathVariable;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RequestParam;
import org.springframework.web.bind.annotation.RestController;
import org.springframework.web.server.ResponseStatusException;

@RestController
@RequestMapping("/api/v2")
public class SuperGroupsV2Controller {
  private final ApiDirectory directory;

  public SuperGroupsV2Controller(ApiDirectory directory) {
    this.directory = directory;
  }

  @GetMapping("/super-group-types")
  public List<String> listSuperGroupTypes() {
    return directory.superGroupTypes();
  }

  @GetMapping("/super-groups")
  public List<SuperGroup> listSuperGroups(
      @RequestParam(value = "type", required = false) String type) {
    return directory.superGroups(type).stream().map(SuperGroup::from).toList();
  }

  @GetMapping("/super-groups/tree")
  public List<SuperGroupTree> getSuperGroupTree(
      @RequestParam(value = "type", required = false) String type,
      @RequestParam(value = "active", required = false) Boolean active) {
    return directory.superGroupTree(type, active).stream().map(SuperGroupTree::from).toList();
  }

  @GetMapping("/super-groups/{id}")
  public SuperGroup getSuperGroup(@PathVariable("id") UUID id) {
    return directory
        .superGroup(id)
        .map(SuperGroup::from)
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Super group not found"));
  }

  @GetMapping("/super-groups/{id}/groups")
  public List<Group> getSuperGroupGroups(
      @PathVariable("id") UUID id,
      @RequestParam(value = "active", required = false) Boolean active) {
    return directory
        .groupsForSuperGroup(id, active)
        .map(list -> list.stream().map(Group::from).toList())
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Super group not found"));
  }

  @GetMapping("/super-groups/{id}/members")
  public List<SuperGroupMember> getSuperGroupMembers(
      @PathVariable("id") UUID id,
      @RequestParam(value = "active", required = false) Boolean active) {
    return directory
        .superGroupMembers(id, active)
        .map(list -> list.stream().map(SuperGroupMember::from).toList())
        .orElseThrow(
            () -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Super group not found"));
  }
}
