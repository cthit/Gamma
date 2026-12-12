package it.chalmers.gamma.adapter.secondary.jdbc.group;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.Texts;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.Order;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.Comparator;
import java.util.List;
import java.util.Optional;
import java.util.UUID;
import org.springframework.dao.DataIntegrityViolationException;
import org.springframework.jdbc.core.JdbcTemplate;
import org.springframework.stereotype.Repository;
import org.springframework.transaction.annotation.Transactional;

@Repository
@Transactional
public class PostRepositoryAdapter implements PostRepository {
  private final JdbcTemplate db;

  public PostRepositoryAdapter(JdbcTemplate db) {
    this.db = db;
  }

  public static final String COLUMNS =
      "p.post_id,p.version AS post_version,p.email_prefix,p.post_order,pt.sv AS post_sv,pt.en AS post_en ";
  public static final String FROM = " g_post p JOIN g_text pt ON pt.text_id=p.post_name ";
  private static final String SELECT = "SELECT " + COLUMNS + " FROM " + FROM;

  public static Post read(ResultSet r, int n) throws SQLException {
    return new Post(
        new PostId(uuid(r, "post_id")),
        r.getInt("post_version"),
        new Text(r.getString("post_sv"), r.getString("post_en")),
        new EmailPrefix(r.getString("email_prefix")),
        new Order(r.getInt("post_order")));
  }

  @Override
  public void save(Post post) {
    UUID id = post.id().value();
    var stored =
        one(
            db,
            "SELECT version FROM g_post WHERE post_id=? FOR NO KEY UPDATE",
            (r, n) -> r.getInt(1),
            id);
    if (isNew(stored, post.version())) {
      db.update(
          "INSERT INTO g_post(post_id,post_name,email_prefix,post_order,version,created_at,updated_at) VALUES(?,?,?,?,1,now(),now())",
          id,
          Texts.insert(db, post.name()),
          post.emailPrefix().value(),
          post.order().value());
    } else {
      UUID text =
          db.queryForObject(
              "UPDATE g_post SET email_prefix=?,post_order=?,version=version+1,updated_at=clock_timestamp() WHERE post_id=? RETURNING post_name",
              UUID.class,
              post.emailPrefix().value(),
              post.order().value(),
              id);
      Texts.update(db, text, post.name());
    }
  }

  @Override
  public void saveAll(List<Post> posts) {
    posts.stream().sorted(Comparator.comparing(p -> p.id().value())).forEachOrdered(this::save);
  }

  @Override
  @Transactional(rollbackFor = PostIsUsedException.class)
  public void delete(PostId postId) throws PostNotFoundException, PostIsUsedException {
    UUID id = postId.value();
    if (!exists(db, "SELECT 1 FROM g_post WHERE post_id=?", id)) throw new PostNotFoundException();
    if (exists(db, "SELECT 1 FROM g_membership WHERE post_id=?", id))
      throw new PostIsUsedException();
    try {
      db.update(
          """
          WITH removed AS (DELETE FROM g_post WHERE post_id=? RETURNING post_name)
          DELETE FROM g_text WHERE text_id IN (SELECT post_name FROM removed)
          """,
          id);
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_membership_post_id_fkey")) throw new PostIsUsedException();
      throw e;
    }
  }

  @Override
  public List<Post> getAll() {
    return db.query(SELECT + " ORDER BY p.post_order", PostRepositoryAdapter::read);
  }

  @Override
  public Optional<Post> get(PostId id) {
    return one(db, SELECT + " WHERE p.post_id=?", PostRepositoryAdapter::read, id.value());
  }

  @Override
  public int numberOfPosts() {
    return db.queryForObject("SELECT count(*) FROM g_post", Integer.class);
  }
}
