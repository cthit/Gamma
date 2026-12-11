package it.chalmers.gamma.adapter.secondary.jpa.group;

import it.chalmers.gamma.adapter.secondary.jpa.text.TextEntity;
import it.chalmers.gamma.adapter.secondary.jpa.util.MutableEntity;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorHelper;
import it.chalmers.gamma.adapter.secondary.jpa.util.PersistenceErrorState;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import jakarta.transaction.Transactional;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.stereotype.Service;

@Service
public class PostRepositoryAdapter implements PostRepository {

  private static final PersistenceErrorState POST_IS_HELD =
      new PersistenceErrorState(
          "g_membership_post_id_fkey", PersistenceErrorState.Type.FOREIGN_KEY_VIOLATION);

  private final PostJpaRepository repository;
  private final MembershipJpaRepository membershipJpaRepository;
  private final PostEntityConverter postEntityConverter;

  public PostRepositoryAdapter(
      PostJpaRepository repository,
      MembershipJpaRepository membershipJpaRepository,
      PostEntityConverter postEntityConverter) {
    this.repository = repository;
    this.membershipJpaRepository = membershipJpaRepository;
    this.postEntityConverter = postEntityConverter;
  }

  @Override
  @Transactional
  public void save(Post post) {
    this.repository.saveAndFlush(toEntity(post));
  }

  @Override
  @Transactional
  public void saveAll(List<Post> posts) {
    // Locked one by one in the order of their ids, whatever order they come in: two saves that
    // locked the same posts in different orders could each wait for the other.
    this.repository.saveAll(
        posts.stream()
            .sorted(Comparator.comparing((Post post) -> post.id().value()))
            .map(this::toEntity)
            .toList());
  }

  @Override
  @Transactional(rollbackOn = PostIsUsedException.class)
  public void delete(PostId postId) throws PostNotFoundException, PostIsUsedException {
    UUID id = postId.value();
    if (!this.repository.existsById(id)) {
      throw new PostNotFoundException();
    }
    if (this.membershipJpaRepository.existsById_Post_Id(id)) {
      throw new PostIsUsedException();
    }
    try {
      this.repository.deleteById(id);
      // Now, so that a membership given meanwhile fails the delete here rather than at commit.
      this.repository.flush();
    } catch (DataIntegrityViolationException e) {
      if (POST_IS_HELD.equals(PersistenceErrorHelper.getState(e))) {
        throw new PostIsUsedException();
      }
      throw e;
    }
  }

  @Override
  public List<Post> getAll() {
    return this.repository.findAllByOrderByOrderAsc().stream()
        .map(this.postEntityConverter::toDomain)
        .toList();
  }

  @Override
  public Optional<Post> get(PostId postId) {
    return this.repository.findById(postId.value()).map(this.postEntityConverter::toDomain);
  }

  @Override
  public int numberOfPosts() {
    return Math.toIntExact(this.repository.count());
  }

  private PostEntity toEntity(Post post) {
    // Locked before the version is checked, so that nothing can change the post between the check
    // and the write.
    MutableEntity.requireVersion(this.repository.lockVersion(post.id().value()), post.version());
    PostEntity postEntity = this.repository.findById(post.id().value()).orElse(new PostEntity());

    postEntity.increaseVersion(post.version());

    postEntity.id = post.id().value();
    postEntity.emailPrefix = post.emailPrefix().value();

    if (postEntity.postName == null) {
      postEntity.postName = new TextEntity();
    }

    postEntity.postName.apply(post.name());

    postEntity.order = post.order().value();

    return postEntity;
  }
}
