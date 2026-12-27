package it.chalmers.gamma.adapter.primary.api.v2;

import it.chalmers.gamma.adapter.primary.api.v2.ApiV2Dtos.Post;
import it.chalmers.gamma.app.directory.ApiDirectory;
import java.util.List;
import org.springframework.web.bind.annotation.GetMapping;
import org.springframework.web.bind.annotation.RequestMapping;
import org.springframework.web.bind.annotation.RestController;

@RestController
@RequestMapping("/api/v2/posts")
public class PostsV2Controller {
  private final ApiDirectory directory;

  public PostsV2Controller(ApiDirectory directory) {
    this.directory = directory;
  }

  @GetMapping
  public List<Post> listPosts() {
    return directory.posts().stream().map(Post::from).toList();
  }
}
