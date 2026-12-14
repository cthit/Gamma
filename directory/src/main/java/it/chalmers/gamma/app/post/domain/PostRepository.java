package it.chalmers.gamma.app.post.domain;

import it.chalmers.gamma.app.common.Text;
import java.util.List;
import java.util.Optional;

public interface PostRepository {

  void add(PostId id, Text name, EmailPrefix emailPrefix);

  void save(PostId id, int version, Text name, EmailPrefix emailPrefix)
      throws PostNotFoundException;

  void setOrder(List<PostId> order, Optional<List<PostId>> loaded) throws PostsChangedException;

  void delete(PostId postId) throws PostNotFoundException, PostIsUsedException;

  List<Post> getAll();

  Optional<Post> get(PostId postId);

  class PostNotFoundException extends Exception {}

  class PostIsUsedException extends Exception {}

  class PostsChangedException extends Exception {}
}
