package it.chalmers.gamma.bootstrap;

import it.chalmers.gamma.groups.PostId;
import it.chalmers.gamma.groups.Posts;
import it.chalmers.gamma.platform.Text;
import org.slf4j.Logger;
import org.slf4j.LoggerFactory;
import org.springframework.stereotype.Component;

@Component
public class PostBootstrap {

  private static final Logger LOGGER = LoggerFactory.getLogger(PostBootstrap.class);

  private final MockData mockData;
  private final Posts posts;
  private final BootstrapSettings bootstrapSettings;

  public PostBootstrap(MockData mockData, Posts posts, BootstrapSettings bootstrapSettings) {
    this.mockData = mockData;
    this.posts = posts;
    this.bootstrapSettings = bootstrapSettings;
  }

  public void createPosts() {
    if (!this.bootstrapSettings.mocking() || !this.posts.list().isEmpty()) {
      return;
    }

    LOGGER.info("========== POST BOOTSTRAP ==========");

    for (MockData.MockPost mockPost : mockData.posts()) {
      this.posts.add(
          new PostId(mockPost.id()),
          new Text(mockPost.postName().sv(), mockPost.postName().en()),
          "");
    }
    LOGGER.info("Posts created");
    LOGGER.info("==========                ==========");
  }
}
