const KEY = "gamma-search-recent";
const KEPT = 6;

interface Stored {
  userId: string;
  keys: string[];
}

function read(): Stored | undefined {
  let stored: unknown;
  try {
    const value = localStorage.getItem(KEY);
    if (value === null) return undefined;
    stored = JSON.parse(value);
  } catch {
    stored = undefined;
  }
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
  forgetRecentSearches();
  return undefined;
}

export function forgetRecentSearches() {
  try {
    localStorage.removeItem(KEY);
  } catch {
    return;
  }
}

export function keepRecentSearchesOf(userId: string | undefined) {
  const stored = read();
  if (stored && stored.userId !== userId) {
    forgetRecentSearches();
  }
}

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

export function rememberSearch(userId: string, key: string) {
  const keys = [key, ...recentSearches(userId).filter((other) => other !== key)].slice(0, KEPT);
  try {
    localStorage.setItem(KEY, JSON.stringify({ userId, keys } satisfies Stored));
  } catch {
    return;
  }
}
