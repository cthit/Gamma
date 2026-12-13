package it.chalmers.gamma.app.post;

import static it.chalmers.gamma.app.authentication.AccessGuard.isAdmin;
import static it.chalmers.gamma.app.authentication.AccessGuard.isSignedIn;

import it.chalmers.gamma.app.authentication.AccessGuard;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.directory.PostSummary;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import java.util.*;
import org.springframework.stereotype.Service;

@Service
public class PostFacade {

  private final AccessGuard accessGuard;
  private final PostRepository postRepository;

  public PostFacade(AccessGuard accessGuard, PostRepository postRepository) {
    this.accessGuard = accessGuard;
    this.postRepository = postRepository;
  }

  public UUID create(NewPost newPost) {
    accessGuard.require(isAdmin());

    PostId postId = PostId.generate();

    if (newPost.svText.isEmpty() || newPost.enText.isEmpty()) {
      throw new IllegalArgumentException("Post names must not be empty");
    }

    this.postRepository.add(
        postId, new Text(newPost.svText, newPost.enText), new EmailPrefix(newPost.emailPrefix));

    return postId.value();
  }

  public void update(UpdatePost updatePost) throws PostRepository.PostNotFoundException {
    accessGuard.require(isAdmin());

    this.postRepository.save(
        new PostId(updatePost.postId),
        updatePost.version,
        new Text(updatePost.svText, updatePost.enText),
        new EmailPrefix(updatePost.emailPrefix));
  }

  public void delete(UUID postId)
      throws PostRepository.PostNotFoundException, PostRepository.PostIsUsedException {
    accessGuard.require(isAdmin());

    this.postRepository.delete(new PostId(postId));
  }

  public Optional<PostSummary> get(UUID postId) {
    this.accessGuard.require(isSignedIn());

    return this.postRepository.get(new PostId(postId)).map(PostSummary::new);
  }

  public List<PostSummary> getAll() {
    this.accessGuard.require(isSignedIn());

    return this.postRepository.getAll().stream().map(PostSummary::new).toList();
  }

  public void setOrder(List<UUID> orderedPosts, Optional<List<UUID>> loaded)
      throws PostRepository.PostsChangedException {
    this.accessGuard.require(isAdmin());

    this.postRepository.setOrder(
        orderedPosts.stream().map(PostId::new).toList(),
        loaded.map(shown -> shown.stream().map(PostId::new).toList()));
  }

  public record NewPost(String svText, String enText, String emailPrefix) {}

  public record UpdatePost(
      UUID postId, int version, String svText, String enText, String emailPrefix) {}
}
