package it.chalmers.gamma.groups;

import java.util.UUID;

public record SuperGroupSummary(
    UUID id,
    int version,
    String name,
    String prettyName,
    String type,
    String svDescription,
    String enDescription) {}
