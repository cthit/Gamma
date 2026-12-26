package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.images.ImageStore;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Refusal;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

@Service
class Me {
  private final People people;
  private final ImageStore images;

  Me(People people, ImageStore images) {
    this.people = people;
    this.images = images;
  }

  Person get() {
    return this.people.find(Caller.me()).orElseThrow(Refusal::denied);
  }

  @Transactional
  public void change(Person.Profile profile, Optional<Person.Profile> loaded) {
    var me = this.people.getForUpdate(Caller.me());
    if (loaded.isPresent() && !loaded.get().equals(me.profile())) throw Refusal.changed();
    this.people.change(me, profile, me.acceptanceYear(), me.email());
  }

  @Transactional
  public ImageUri setAvatar(byte[] image) {
    var me = Caller.me();
    this.people.lockExisting(me);
    var avatar = this.images.save(image);
    this.people.setAvatar(me, avatar);
    return avatar;
  }

  @Transactional
  public void removeAvatar() {
    var me = Caller.me();
    this.people.lockExisting(me);
    this.people.removeAvatar(me);
  }
}
