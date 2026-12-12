package it.chalmers.gamma.app.user;

import java.util.UUID;

public record AdminProfile(
    String cid,
    String nick,
    String firstName,
    String lastName,
    UUID id,
    int version,
    int acceptanceYear,
    String email,
    boolean locked,
    String language) {}
