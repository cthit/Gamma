package it.chalmers.gamma.adapter.secondary.jpa.group;

import it.chalmers.gamma.adapter.secondary.jpa.supergroup.SuperGroupEntity;
import it.chalmers.gamma.adapter.secondary.jpa.util.MutableEntity;
import jakarta.persistence.*;
import java.util.List;
import java.util.UUID;

@Entity
@Table(name = "g_group")
public class GroupEntity extends MutableEntity<UUID> {

  @Id
  @Column(name = "group_id", columnDefinition = "uuid")
  protected UUID id;

  @Column(name = "e_name")
  protected String name;

  @Column(name = "pretty_name")
  protected String prettyName;

  @Column(name = "year_start")
  protected Short yearStart;

  @Column(name = "year_end")
  protected Short yearEnd;

  @ManyToOne
  @JoinColumn(name = "super_group_id")
  protected SuperGroupEntity superGroup;

  @OneToMany(mappedBy = "id.group", cascade = CascadeType.ALL, orphanRemoval = true)
  protected List<MembershipEntity> members;

  @OneToOne(mappedBy = "group", cascade = CascadeType.ALL, orphanRemoval = true)
  protected GroupImagesEntity groupImages;

  protected GroupEntity() {}

  protected List<MembershipEntity> getMembers() {
    return members;
  }

  @Override
  public UUID getId() {
    return this.id;
  }

  public SuperGroupEntity getSuperGroup() {
    return this.superGroup;
  }

  @Override
  public java.time.Instant getCreatedAt() {
    return super.getCreatedAt();
  }

  public String getName() {
    return this.name;
  }
}
