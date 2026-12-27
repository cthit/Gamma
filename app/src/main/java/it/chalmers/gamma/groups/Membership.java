package it.chalmers.gamma.groups;

import org.jspecify.annotations.Nullable;

public record Membership(GroupSummary group, Post post, @Nullable String unofficialPostName) {}
