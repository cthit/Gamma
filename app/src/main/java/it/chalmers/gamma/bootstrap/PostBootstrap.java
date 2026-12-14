package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PostBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(PostBootstrap.class);

  private final MockData mockData;
  private final PostRepository postRepository;
  private final BootstrapSettings bootstrapSettings;

  public PostBootstrap(
      MockData mockData, PostRepository postRepository, BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.postRepository = postRepository;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createPosts() {
    if (!this.bootstrapSettings.mocking() || !this.postRepository.getAll().isEmpty()) {
      return;
    }

    LOGGER.info("========== POST BOOTSTRAP ==========");

    for (MockData.MockPost mockPost : mockData.posts()) {
      this.postRepository.add(
          new PostId(mockPost.id()),
          new Text(mockPost.postName().sv(), mockPost.postName().en()),
          EmailPrefix.none());
    }
    LOGGER.info("Posts created");
    LOGGER.info("==========                ==========");
  }
}
