package it.chalmers.gamma.adapter.secondary.jdbc.group;

import static it.chalmers.gamma.adapter.secondary.jdbc.JdbcRows.*;

import it.chalmers.gamma.adapter.secondary.jdbc.Texts;
import it.chalmers.gamma.app.common.StaleDomainObjectException;
import it.chalmers.gamma.app.common.Text;
import it.chalmers.gamma.app.post.domain.EmailPrefix;
import it.chalmers.gamma.app.post.domain.Order;
import it.chalmers.gamma.app.post.domain.Post;
import it.chalmers.gamma.app.post.domain.PostId;
import it.chalmers.gamma.app.post.domain.PostRepository;
import java.sql.ResultSet;
import java.sql.SQLException;
import java.util.HashSet;
import java.util.List;
import java.util.Optional;
import java.util.Set;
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

  private static final String SELECT =
      """
      SELECT p.post_id,p.version AS post_version,p.email_prefix,p.post_order,pt.sv AS post_sv,pt.en AS post_en
      FROM g_post p JOIN g_text pt ON pt.text_id=p.post_name
      """;

  private static Post read(ResultSet r, int n) throws SQLException {
    return new Post(
        new PostId(uuid(r, "post_id")),
        r.getInt("post_version"),
        new Text(r.getString("post_sv"), r.getString("post_en")),
        new EmailPrefix(r.getString("email_prefix")),
        new Order(r.getInt("post_order")));
  }

  private void serialize() {
    db.execute("SELECT pg_advisory_xact_lock(7102468)");
  }

  private void renumber() {
    db.update(
        """
        UPDATE g_post p SET post_order=n.position
        FROM (SELECT post_id,row_number() OVER (ORDER BY post_order,post_id)-1 AS position FROM g_post) n
        WHERE n.post_id=p.post_id AND p.post_order IS DISTINCT FROM n.position
        """);
  }

  @Override
  public void add(PostId id, Text name, EmailPrefix emailPrefix) {
    serialize();
    renumber();
    db.update(
        """
        INSERT INTO g_post(post_id,post_name,email_prefix,post_order,version,created_at,updated_at)
        VALUES(?,?,?,(SELECT count(*) FROM g_post),1,now(),now())
        """,
        id.value(),
        Texts.insert(db, name),
        emailPrefix.value());
  }

  @Override
  public void save(PostId id, int version, Text name, EmailPrefix emailPrefix)
      throws PostNotFoundException {
    int stored =
        one(
                db,
                "SELECT coalesce(version,0) FROM g_post WHERE post_id=? FOR NO KEY UPDATE",
                (r, n) -> r.getInt(1),
                id.value())
            .orElseThrow(PostNotFoundException::new);
    if (stored != version) throw new StaleDomainObjectException();
    UUID text =
        db.queryForObject(
            "UPDATE g_post SET email_prefix=?,version=coalesce(version, 0)+1,updated_at=clock_timestamp() WHERE post_id=? RETURNING post_name",
            UUID.class,
            emailPrefix.value(),
            id.value());
    Texts.update(db, text, name);
  }

  @Override
  @Transactional(rollbackFor = PostsChangedException.class)
  public void setOrder(List<PostId> order, Optional<List<PostId>> loaded)
      throws PostsChangedException {
    serialize();
    var ids = order.stream().map(PostId::value).toList();
    var stored =
        db.queryForList("SELECT post_id FROM g_post ORDER BY post_order,post_id", UUID.class);
    if (loaded
        .filter(shown -> !shown.stream().map(PostId::value).toList().equals(stored))
        .isPresent()) throw new PostsChangedException();
    if (ids.size() != stored.size() || !Set.copyOf(stored).equals(new HashSet<>(ids)))
      throw new PostsChangedException();
    db.update(
        """
        UPDATE g_post p SET post_order=n.position-1
        FROM unnest(?::uuid[]) WITH ORDINALITY AS n(post_id,position)
        WHERE n.post_id=p.post_id AND p.post_order IS DISTINCT FROM n.position-1
        """,
        (Object) ids.toArray(UUID[]::new));
  }

  @Override
  @Transactional(rollbackFor = PostIsUsedException.class)
  public void delete(PostId postId) throws PostNotFoundException, PostIsUsedException {
    UUID id = postId.value();
    serialize();
    if (!exists(db, "SELECT 1 FROM g_post WHERE post_id=?", id)) throw new PostNotFoundException();
    if (exists(db, "SELECT 1 FROM g_membership WHERE post_id=?", id))
      throw new PostIsUsedException();
    try {
      db.update("DELETE FROM g_post WHERE post_id=?", id);
    } catch (DataIntegrityViolationException e) {
      if (violates(e, "g_membership_post_id_fkey")) throw new PostIsUsedException();
      throw e;
    }
    renumber();
  }

  @Override
  public List<Post> getAll() {
    return db.query(SELECT + " ORDER BY p.post_order,p.post_id", PostRepositoryAdapter::read);
  }

  @Override
  public Optional<Post> get(PostId id) {
    return one(db, SELECT + " WHERE p.post_id=?", PostRepositoryAdapter::read, id.value());
  }
}
