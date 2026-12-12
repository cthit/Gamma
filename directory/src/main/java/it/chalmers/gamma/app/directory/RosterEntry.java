package it.chalmers.gamma.app.directory;

import it.chalmers.gamma.app.user.PublicProfile;

public record RosterEntry(PublicProfile user, PostSummary post, String unofficialPostName) {}
