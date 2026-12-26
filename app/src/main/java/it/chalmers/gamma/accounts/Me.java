package it.chalmers.gamma.accounts;

import it.chalmers.gamma.access.Caller;
import it.chalmers.gamma.images.ImageFile;
import it.chalmers.gamma.images.ImageService;
import it.chalmers.gamma.images.ImageService.ImageCouldNotBeSavedException;
import it.chalmers.gamma.images.ImageUri;
import it.chalmers.gamma.people.People;
import it.chalmers.gamma.people.Person;
import it.chalmers.gamma.platform.Refusal;
import java.util.Optional;
import org.springframework.stereotype.Service;
import org.springframework.transaction.annotation.Transactional;

/** What people change about their own account, apart from how they sign in. */
@Service
public class Me {
  private final People people;
  private final ImageService images;

  Me(People people, ImageService images) {
    this.people = people;
    this.images = images;
  }

  Person get() {
    return this.people.find(Caller.me()).orElseThrow(Refusal::denied);
  }

  /** {@code loaded} is what the form showed before it was edited, if the page tells. */
  @Transactional
  public void change(Person.Profile profile, Optional<Person.Profile> loaded) {
    var me = this.people.lockExisting(Caller.me());
    if (loaded.isPresent() && !loaded.get().equals(me.profile())) throw Refusal.changed();
    this.people.change(me, profile, me.acceptanceYear(), me.email());
  }

  @Transactional
  public ImageUri setAvatar(ImageFile image) throws ImageCouldNotBeSavedException {
    var me = this.people.lockExisting(Caller.me());
    var avatar = this.images.saveImage(image);
    this.people.setAvatar(me.id(), avatar);
    return avatar;
  }

  /** The file is deleted later, with other images that nothing uses. */
  @Transactional
  public void removeAvatar() {
    var me = this.people.lockExisting(Caller.me());
    this.people.removeAvatar(me.id());
  }
}
