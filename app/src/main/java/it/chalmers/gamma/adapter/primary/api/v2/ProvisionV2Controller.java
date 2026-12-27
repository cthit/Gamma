package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.app.accountscaffold.AccountScaffoldFacade;
import it.chalmers.gamma.app.accountscaffold.AccountScaffoldQueries;
import java.util.List;
import java.util.UUID;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v2/provision")
public class ProvisionV2Controller {
  private final AccountScaffoldFacade accountScaffoldFacade;

  public ProvisionV2Controller(AccountScaffoldFacade accountScaffoldFacade) {
    this.accountScaffoldFacade = accountScaffoldFacade;
  }

  @GetMapping("/users")
  public List<ProvisionUser> getUsers() {
    return accountScaffoldFacade.getProvisionUsers().stream().map(ProvisionUser::from).toList();
  }

  @GetMapping("/super-groups")
  public List<ProvisionSuperGroup> getSuperGroups() {
    return accountScaffoldFacade.getActiveSuperGroups().stream()
        .map(ProvisionSuperGroup::from)
        .toList();
  }

  public record ProvisionUser(
      UUID id,
      String cid,
      String email,
      String nick,
      String firstName,
      String lastName,
      boolean locked) {
    static ProvisionUser from(AccountScaffoldQueries.ProvisionUser u) {
      return new ProvisionUser(
          u.id(), u.cid(), u.email(), u.nick(), u.firstName(), u.lastName(), u.locked());
    }
  }

  public record ProvisionPost(UUID id, String nameSv, String nameEn, String emailPrefix) {
    static ProvisionPost from(AccountScaffoldQueries.Post p) {
      return new ProvisionPost(p.postId(), p.svText(), p.enText(), p.emailPrefix());
    }
  }

  public record ProvisionMemberUser(
      String cid, String email, String nick, String firstName, String lastName) {
    static ProvisionMemberUser from(AccountScaffoldQueries.User u) {
      return new ProvisionMemberUser(u.cid(), u.email(), u.nick(), u.firstName(), u.lastName());
    }
  }

  public record ProvisionMember(ProvisionPost post, ProvisionMemberUser user) {
    static ProvisionMember from(AccountScaffoldQueries.Assignment a) {
      return new ProvisionMember(ProvisionPost.from(a.post()), ProvisionMemberUser.from(a.user()));
    }
  }

  public record ProvisionGroup(String name, String prettyName, List<ProvisionMember> members) {
    static ProvisionGroup from(AccountScaffoldQueries.Group g) {
      return new ProvisionGroup(
          g.name(), g.prettyName(), g.members().stream().map(ProvisionMember::from).toList());
    }
  }

  public record ProvisionSuperGroup(
      String name,
      String prettyName,
      String type,
      boolean useManagedAccount,
      List<ProvisionGroup> groups) {
    static ProvisionSuperGroup from(AccountScaffoldQueries.SuperGroup s) {
      return new ProvisionSuperGroup(
          s.name(),
          s.prettyName(),
          s.type(),
          s.useManagedAccount(),
          s.groups().stream().map(ProvisionGroup::from).toList());
    }
  }
}
