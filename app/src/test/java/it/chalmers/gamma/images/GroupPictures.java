package it.chalmers.gamma.images;

import com.google.protobuf.ByteString;
import it.chalmers.gamma.rpc.v1.GetGroupRequest;
import it.chalmers.gamma.rpc.v1.GetGroupResponse;
import it.chalmers.gamma.rpc.v1.Group;
import it.chalmers.gamma.rpc.v1.GroupImageKind;
import it.chalmers.gamma.rpc.v1.GroupsServiceRpc;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageRequest;
import it.chalmers.gamma.rpc.v1.RemoveGroupImageResponse;
import it.chalmers.gamma.rpc.v1.SetGroupImageRequest;
import it.chalmers.gamma.rpc.v1.SetGroupImageResponse;
import it.chalmers.gamma.testing.Browser;
import it.chalmers.gamma.testing.Picture;
import java.util.UUID;

/** Someone who looks at the images of a group and changes them. */
record GroupPictures(Browser browser, UUID group) {

  SetGroupImageResponse set(GroupImageKind kind, Picture picture) {
    return set(this.group.toString(), kind, picture);
  }

  SetGroupImageResponse set(String group, GroupImageKind kind, Picture picture) {
    return groups()
        .setGroupImage(
            SetGroupImageRequest.newBuilder()
                .setGroupId(group)
                .setKind(kind)
                .setImage(ByteString.copyFrom(picture.bytes()))
                .build());
  }

  RemoveGroupImageResponse remove(GroupImageKind kind) {
    return remove(this.group.toString(), kind);
  }

  RemoveGroupImageResponse remove(String group, GroupImageKind kind) {
    return groups()
        .removeGroupImage(
            RemoveGroupImageRequest.newBuilder().setGroupId(group).setKind(kind).build());
  }

  /** The page of the group, which also says whether this person may change the images. */
  GetGroupResponse page() {
    return groups().getGroup(GetGroupRequest.newBuilder().setId(this.group.toString()).build());
  }

  Group shown() {
    return page().getGroup();
  }

  private GroupsServiceRpc groups() {
    return this.browser.rpc(GroupsServiceRpc.class);
  }
}
