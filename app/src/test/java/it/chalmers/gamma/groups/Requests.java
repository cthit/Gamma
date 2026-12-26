package it.chalmers.gamma.groups;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.CreateGroupRequest;
import it.chalmers.gamma.rpc.v1.CreateSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.GroupFields;
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupMember;
import it.chalmers.gamma.rpc.v1.MemberFields;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageRequest;
import it.chalmers.gamma.rpc.v1.SetGroupImageRequest;
import it.chalmers.gamma.rpc.v1.SuperGroupFields;
import it.chalmers.gamma.rpc.v1.UpdateGroupRequest;
import it.chalmers.gamma.rpc.v1.UpdateSuperGroupRequest;
import it.chalmers.gamma.rpc.v1.YearKind;
import it.chalmers.gamma.testing.Person;
import it.chalmers.gamma.testing.Refused;
import java.util.List;
import java.util.UUID;

/** The long requests of this package, and short forms of the answers. */
final class Requests {

  static final String STALE =
      "This item was modified by someone else while you were editing it. Reload the page to get"
          + " the latest version, then apply your changes again.";

  private Requests() {}

  /** A group without years. */
  static GroupFields.Builder groupFields(String name, UUID superGroup, MemberFields... members) {
    return GroupFields.newBuilder()
        .setName(name)
        .setPrettyName(name)
        .setYearKind(YearKind.YEAR_KIND_NONE)
        .setSuperGroupId(superGroup.toString())
        .addAllMembers(List.of(members));
  }

  static MemberFields holds(Person person, UUID post) {
    return holds(person, post, "");
  }

  static MemberFields holds(Person person, UUID post, String ownPostName) {
    return MemberFields.newBuilder()
        .setUserId(person.id())
        .setPostId(post.toString())
        .setUnofficialPostName(ownPostName)
        .build();
  }

  static CreateGroupRequest create(GroupFields.Builder fields) {
    return CreateGroupRequest.newBuilder().setGroup(fields).build();
  }

  static UpdateGroupRequest update(UUID group, int version, GroupFields.Builder fields) {
    return UpdateGroupRequest.newBuilder()
        .setId(group.toString())
        .setVersion(version)
        .setGroup(fields)
        .build();
  }

  static GetGroupRequest group(UUID id) {
    return GetGroupRequest.newBuilder().setId(id.toString()).build();
  }

  /** Who has which post, such as "alice: Chairman (Big boss)". */
  static List<String> roster(List<GroupMember> members) {
    return members.stream()
        .map(member ->
            member.getNick()
                + ": "
                + member.getPostName()
                + (member.getUnofficialPostName().isEmpty()
                    ? ""
                    : " (" + member.getUnofficialPostName() + ")"))
        .toList();
  }

  static SuperGroupFields.Builder superGroupFields(String name, String type) {
    return SuperGroupFields.newBuilder().setName(name).setPrettyName(name).setType(type);
  }

  static CreateSuperGroupRequest create(SuperGroupFields.Builder fields) {
    return CreateSuperGroupRequest.newBuilder().setSuperGroup(fields).build();
  }

  static UpdateSuperGroupRequest update(UUID id, int version, SuperGroupFields.Builder fields) {
    return UpdateSuperGroupRequest.newBuilder()
        .setId(id.toString())
        .setVersion(version)
        .setSuperGroup(fields)
        .build();
  }

  static GetSuperGroupRequest superGroup(UUID id) {
    return GetSuperGroupRequest.newBuilder().setId(id.toString()).build();
  }

  static SetGroupImageRequest setImage(UUID group, GroupImageKind kind, Picture picture) {
    return SetGroupImageRequest.newBuilder()
        .setGroupId(group.toString())
        .setKind(kind)
        .setImage(ByteString.copyFrom(picture.bytes()))
        .build();
  }

  static RemoveGroupImageRequest removeImage(UUID group, GroupImageKind kind) {
    return RemoveGroupImageRequest.newBuilder().setGroupId(group.toString()).setKind(kind).build();
  }

  /** "ok", or the code of the refusal, for calls of which only some may succeed. */
  static String outcome(Runnable call) {
    try {
      call.run();
      return "ok";
    } catch (Refused refused) {
      return refused.code();
    }
  }
}
