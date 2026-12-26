package it.chalmers.gamma.clients;

import it.chalmers.gamma.groups.Post;
import it.chalmers.gamma.groups.SuperGroupSummary;
import it.chalmers.gamma.people.PublicProfile;
import java.util.List;

/** An authority and who has it, in the order they are shown. */
record Authority(
    String name,
    List<SuperGroupSummary> superGroups,
    List<PostIn> posts,
    List<PublicProfile> people) {

  record PostIn(SuperGroupSummary superGroup, Post post) {}
}
