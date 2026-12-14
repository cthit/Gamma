export interface PostGroup<T> {
  id: string;
  first: T;
  posts: T[];
}

export function postsBy<T extends { postId: string }>(
  assignments: readonly T[],
  identify: (assignment: T) => string,
): PostGroup<T>[] {
  const groups = new Map<string, PostGroup<T>>();
  for (const assignment of assignments) {
    const id = identify(assignment);
    const group = groups.get(id);
    if (group) group.posts.push(assignment);
    else groups.set(id, { id, first: assignment, posts: [assignment] });
  }
  return [...groups.values()];
}
