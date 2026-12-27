package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.Group;
import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.GroupMember;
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
@RequestMapping("/api/v2/groups")
public class GroupsV2Controller {
  private final ApiDirectory directory;

  public GroupsV2Controller(ApiDirectory directory) {
    this.directory = directory;
  }

  @GetMapping
  public List<Group> listGroups(
      @RequestParam(value = "superGroupId", required = false) UUID superGroupId,
      @RequestParam(value = "type", required = false) String type,
      @RequestParam(value = "active", required = false) Boolean active) {
    return directory.groups(superGroupId, type, active).stream().map(Group::from).toList();
  }

  @GetMapping("/{id}")
  public Group getGroup(@PathVariable("id") UUID id) {
    return directory
        .group(id)
        .map(Group::from)
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found"));
  }

  @GetMapping("/{id}/members")
  public List<GroupMember> getGroupMembers(@PathVariable("id") UUID id) {
    return directory
        .groupMembers(id)
        .map(list -> list.stream().map(GroupMember::from).toList())
        .orElseThrow(() -> new ResponseStatusException(HttpStatus.NOT_FOUND, "Group not found"));
  }
}
