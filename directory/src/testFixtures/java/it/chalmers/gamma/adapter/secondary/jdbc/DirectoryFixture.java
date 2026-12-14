package it.chalmers.gamma.adapter.secondary.jdbc;

import it.chalmers.gamma.adapter.secondary.jdbc.group.GroupRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.group.PostRepositoryAdapter;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.JdbcAlumniLinks;
import it.chalmers.gamma.adapter.secondary.jdbc.supergroup.SuperGroupRepositoryAdapter;
import it.chalmers.gamma.app.common.PrettyName;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.group.domain.Group;
import it.chalmers.gamma.app.group.domain.GroupMember;
import it.chalmers.gamma.app.group.domain.GroupRepository;
import it.chalmers.gamma.app.group.domain.GroupRepository.UnofficialPostNameChange;
import it.chalmers.gamma.app.group.domain.UnofficialPostName;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroup;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupId;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupRepository;
import it.chalmers.gamma.app.supergroup.domain.SuperGroupType;
import it.chalmers.gamma.app.user.domain.Name;
import it.chalmers.gamma.app.user.domain.UserId;
import java.util.*;
import org.junit.jupiter.api.*;

public abstract class DirectoryFixture extends PostgresTest {
  protected GroupRepository groups;
  protected PostRepository posts;
  protected SuperGroupRepository parents;
  protected final SuperGroupType type = new SuperGroupType("committee");
  protected Group group;
  protected Post post;

  @Override
  protected void configure() {
    context.register(
        GroupRepositoryAdapter.class,
        PostRepositoryAdapter.class,
        SuperGroupRepositoryAdapter.class,
        JdbcAlumniLinks.class);
  }

  @BeforeEach
  protected final void seedDirectory() throws Exception {
    posts = context.getBean(PostRepository.class);
    groups = context.getBean(GroupRepository.class);
    parents = context.getBean(SuperGroupRepository.class);
    db.update(
        "INSERT INTO g_super_group_type(super_group_type_name,created_at) VALUES(?,now())",
        type.value());
    parents.save(
        new SuperGroup(
            SuperGroupId.generate(),
            0,
            new Name("digit"),
            new PrettyName("digIT"),
            type,
            new Text()));
    post = addPost(1);
    var root =
        Group.create(
            new Name("digit-25"),
            new PrettyName("digIT"),
            Optional.empty(),
            parents.getAll().getFirst().id());
    groups.save(root.withGroupMembers(List.of(member(user, post), member(hidden, post))));
    group = groups.get(root.id()).orElseThrow();
  }

  protected Post addPost(int order) {
    var id = PostId.generate();
    posts.add(id, new Text("Post", "Position"), EmailPrefix.none());
    db.update("UPDATE g_post SET post_order=? WHERE post_id=?", order, id.value());
    return posts.get(id).orElseThrow();
  }

  protected GroupMember member(UserId id, Post position) {
    return new GroupMember(id, position.id(), UnofficialPostName.none());
  }

  protected Group reload() {
    return groups.get(group.id()).orElseThrow();
  }

  protected UnofficialPostNameChange rename(Post position, String from) {
    return new UnofficialPostNameChange(position.id(), from, new UnofficialPostName("Captain"));
  }
}
