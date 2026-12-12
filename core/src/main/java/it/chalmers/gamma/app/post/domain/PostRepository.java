package it.chalmers.gamma.app.post.domain;

import java.util.List;
import java.util.Optional;

public interface PostRepository {

  void save(Post post);

  void saveAll(List<Post> posts);

  /** Deletes a post, unless someone holds it in a group. */
  void delete(PostId postId) throws PostNotFoundException, PostIsUsedException;

  List<Post> getAll();

  Optional<Post> get(PostId postId);

  int numberOfPosts();

  class PostNotFoundException extends Exception {}

  /** Members of groups hold the post, so it can't be deleted. */
  class PostIsUsedException extends Exception {}
}
