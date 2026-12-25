package it.chalmers.gamma.people;

import java.util.UUID;

public record AdminProfile(
    String cid,
    String nick,
    String firstName,
    String lastName,
    UUID id,
    int acceptanceYear,
    String email,
    boolean locked,
    String language) {}
