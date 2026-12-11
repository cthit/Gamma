/**
 * What the signed in user chose in the search lately, kept in this browser so that it is there
 * the next time. It is kept with the id of its user and is only ever theirs: on a shared computer,
 * the next person must not see who the previous one looked up. It is forgotten when a logout form
 * is submitted, and whenever the session turns out to be someone else's or no one's, however the
 * session ended: signing out, here or in another tab, the session expiring, or the account being
 * deleted.
 */
const KEY = "gamma-search-recent";
const KEPT = 6;

interface Stored {
  userId: string;
  keys: string[];
}

/** What is stored, or undefined when nothing is, or something that isn't a user's searches. */
function read(): Stored | undefined {
  try {
    const value = localStorage.getItem(KEY);
    if (value === null) {
      return undefined;
    }
    const stored: unknown = JSON.parse(value);
    if (
      typeof stored === "object" &&
      stored !== null &&
      "userId" in stored &&
      typeof stored.userId === "string" &&
      "keys" in stored &&
      Array.isArray(stored.keys)
    ) {
      return {
        userId: stored.userId,
        keys: stored.keys.filter((key): key is string => typeof key === "string"),
      };
    }
  } catch {
    // Unreadable, so forgotten below.
  }
  // Such as the searches of an earlier version, which weren't kept with their user.
  forgetRecentSearches();
  return undefined;
}

/** Forgets the recent searches, whoever's they are. */
export function forgetRecentSearches() {
  try {
    localStorage.removeItem(KEY);
  } catch {
    // Nothing is stored without storage.
  }
}

/** Forgets the recent searches unless they are those of `userId`, the user of the session. */
export function keepRecentSearchesOf(userId: string | undefined) {
  const stored = read();
  if (stored && stored.userId !== userId) {
    forgetRecentSearches();
  }
}

/** The recent searches of `userId`, newest first. Those of anyone else are forgotten. */
export function recentSearches(userId: string): string[] {
  const stored = read();
  if (stored?.userId === userId) {
    return stored.keys;
  }
  if (stored) {
    forgetRecentSearches();
  }
  return [];
}

/** Remembers that `userId` chose `key` in the search. */
export function rememberSearch(userId: string, key: string) {
  const keys = [key, ...recentSearches(userId).filter((other) => other !== key)].slice(0, KEPT);
  try {
    localStorage.setItem(KEY, JSON.stringify({ userId, keys } satisfies Stored));
  } catch {
    // Not remembered.
  }
}
