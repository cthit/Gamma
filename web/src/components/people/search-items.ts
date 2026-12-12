import type { SearchGroup } from "@/gen/gamma/web/v1/search_pb";
import { userAvatarUrl, groupAvatarUrl, groupBannerUrl } from "@/lib/images";
import { fold, type SearchIndex } from "@/lib/search-index";

export type ItemType = "people" | "groups" | "posts" | "pages" | "admin";

export const SECTIONS: { type: ItemType; label: string }[] = [
  { type: "people", label: "People" },
  { type: "groups", label: "Groups" },
  { type: "posts", label: "Posts" },
  { type: "pages", label: "Pages" },
  { type: "admin", label: "Admin" },
];

export type Thumb =
  | { kind: "avatar"; src: string }
  | { kind: "patch"; src: string; old: boolean }
  | { kind: "banner"; src: string; old: boolean }
  | { kind: "icon"; text: string };

export interface SearchItem {
  /** Unique, and kept in the recent searches. */
  key: string;
  type: ItemType;
  path: string;
  title: string;
  sub: string;
  /** What the item is found by. */
  keys: string[];
  thumb: Thumb;
  /** A single group of a super group with several, which only wins when years are typed. */
  group?: boolean;
}

const PAGES: [string, string, string[]][] = [
  ["Home", "/", ["start", "me", "my page", "profile"]],
  ["Groups", "/groups", ["committees", "super groups", "board", "societies"]],
  ["People", "/users", ["users", "directory", "members"]],
  ["Your accepted clients", "/me/accepted-clients", ["apps", "oauth", "signed in"]],
  ["Your clients", "/my-clients", ["apps", "developer", "oauth"]],
  ["Make a client", "/my-clients/create", ["new client", "oauth", "developer"]],
  [
    "Sign in and security",
    "/me/security",
    ["password", "passkey", "two factor", "2fa", "authenticator", "recovery key"],
  ],
  ["User agreement", "/user-agreement", ["terms", "gdpr"]],
  ["Delete your account", "/delete-your-account", ["remove", "gdpr"]],
];

const ADMIN: [string, string, string[]][] = [
  ["Posts", "/posts", ["roles", "titles"]],
  ["Types", "/types", ["super group types"]],
  ["Official clients", "/clients", ["oauth", "apps"]],
  ["User clients", "/user-clients", ["oauth", "apps"]],
  ["Api keys", "/api-keys", ["token", "api"]],
  ["Activation codes", "/activation-codes", ["register", "signup"]],
  ["Admins", "/admins", ["administrators"]],
  ["Gdpr trained", "/gdpr", ["gdpr"]],
  ["Data deletion", "/data-deletion", ["gdpr", "delete", "requests"]],
  ["Allow lists", "/allow-list", ["cid", "register"]],
  ["Throttling", "/throttling", ["rate limit", "blocked"]],
  ["Create user", "/users/create", ["new user", "account"]],
  ["New super group", "/super-groups/create", ["create super group", "committee"]],
  ["New group", "/groups/create", ["create group", "new year"]],
  ["New post", "/posts/create", ["create post"]],
  ["New official client", "/clients/create", ["oauth", "create client"]],
  ["New api key", "/api-keys/create", ["token", "create api key"]],
];

/** The pages shown before anything is typed. */
export const QUICK = ["page:/", "page:/users", "page:/groups", "page:/me/security"];

const enc = encodeURIComponent;
const yy = (year: number) => String(year % 100).padStart(2, "0");

/** A group is found by its name and its years however they are typed: "2023", "23", "23/24". */
function groupKeys(group: SearchGroup): string[] {
  const keys = [group.name, group.baseName];
  for (const year of [group.yearStart, group.yearEnd]) {
    if (year !== undefined) keys.push(String(year), yy(year));
  }
  if (group.yearEnd !== undefined && group.yearStart !== undefined) {
    keys.push(group.years, `${group.yearStart}/${group.yearEnd}`);
  }
  return keys;
}

export function buildItems(index: SearchIndex): SearchItem[] {
  const people = new Map(index.people.map((person) => [person.id, person]));
  const posts = new Map(index.posts.map((post) => [post.id, post]));
  const fullName = (userId: string) => {
    const person = people.get(userId);
    return person ? `${person.firstName} ${person.lastName}` : "";
  };
  const lineup = (group: SearchGroup) =>
    [...new Set(group.members.map((m) => people.get(m.userId)?.nick).filter(Boolean))].join(", ");

  // What people do now: their posts in the newest group of each super group that isn't alumni.
  const now = new Map<string, string[]>();
  for (const superGroup of index.superGroups) {
    const latest = superGroup.groups[0];
    if (!latest || superGroup.type === "alumni") continue;
    for (const member of latest.members) {
      const post = posts.get(member.postId)?.enName ?? "";
      now.set(member.userId, [...(now.get(member.userId) ?? []), `${post}, ${superGroup.name}`]);
    }
  }

  const items: SearchItem[] = [];
  for (const person of index.people) {
    const name = `${person.firstName} ${person.lastName}`;
    items.push({
      key: `person:${person.id}`,
      type: "people",
      path: `/users/${enc(person.id)}`,
      title: name,
      sub: [person.nick, person.cid, ...(now.get(person.id) ?? [])].join(" · "),
      keys: [name, person.firstName, person.lastName, person.nick, person.cid],
      thumb: { kind: "avatar", src: userAvatarUrl(person.id, person.avatarVersion) },
    });
  }
  for (const superGroup of index.superGroups) {
    const latest = superGroup.groups[0];
    const single = superGroup.groups.length === 1;
    const old = superGroup.type === "alumni";
    items.push({
      key: `sg:${superGroup.id}`,
      type: "groups",
      path: `/super-groups/${enc(superGroup.id)}`,
      title: superGroup.name,
      sub: latest ? lineup(latest) : superGroup.typeLabel,
      // A super group with one group stands in for it, so that group's names and members find it.
      keys: [
        superGroup.name,
        superGroup.typeLabel,
        superGroup.description,
        ...(single && latest
          ? [...groupKeys(latest), ...latest.members.map((m) => fullName(m.userId))]
          : []),
      ],
      thumb: latest
        ? {
            kind: "patch",
            src: groupAvatarUrl(latest.id, latest.avatarVersion),
            old,
          }
        : { kind: "icon", text: "#" },
    });
    if (single) continue;
    for (const group of superGroup.groups) {
      items.push({
        key: `g:${group.id}`,
        type: "groups",
        path: `/super-groups/${enc(superGroup.id)}#g-${enc(group.id)}`,
        title: group.name,
        sub: lineup(group),
        keys: [
          ...groupKeys(group),
          superGroup.name,
          ...group.members.map((m) => fullName(m.userId)),
        ],
        thumb: {
          kind: "banner",
          src: groupBannerUrl(group.id, group.bannerVersion),
          old,
        },
        group: true,
      });
    }
  }
  for (const post of index.posts) {
    items.push({
      key: `post:${post.id}`,
      type: "posts",
      path: `/posts/${enc(post.id)}`,
      title: post.enName,
      sub: post.svName,
      keys: [post.enName, post.svName, post.emailPrefix].filter(Boolean),
      thumb: { kind: "icon", text: "+" },
    });
  }
  for (const [title, path, keys] of PAGES) {
    items.push(page("pages", title, path, keys));
  }
  if (index.me) {
    const nick = people.get(index.me)?.nick ?? "";
    items.push({
      ...page("pages", "Your public page", `/users/${enc(index.me)}`, ["profile", nick]),
      key: "page:me",
    });
  }
  if (index.admin) {
    for (const [title, path, keys] of ADMIN) {
      items.push(page("admin", title, path, keys));
    }
    for (const superGroup of index.superGroups) {
      if (superGroup.type === "alumni") continue;
      const title = `New group in ${superGroup.name}`;
      items.push(
        page("admin", title, `/groups/create?superGroup=${enc(superGroup.id)}`, [
          "new year",
          "next year",
          "start",
        ]),
      );
    }
  }
  return items;
}

function page(type: "pages" | "admin", title: string, path: string, keys: string[]): SearchItem {
  return {
    key: `${type === "admin" ? "admin" : "page"}:${path}`,
    type,
    path,
    title,
    sub: "",
    keys: [title, ...keys],
    thumb: { kind: "icon", text: type === "admin" ? ">" : "/" },
  };
}

const WORD_START = /[\s\-_.'’@(/]/;

/**
 * How well a typed word matches a text: best at the start of a word, then inside one, and (from
 * three letters) as letters in order close together. Null when it doesn't match.
 */
function matchToken(token: string, text: string): number | null {
  const t = fold(text);
  const at = t.indexOf(token);
  if (at !== -1) {
    let word = -1;
    for (let i = at; i !== -1; i = t.indexOf(token, i + 1)) {
      if (i === 0 || WORD_START.test(t[i - 1] ?? "")) {
        word = i;
        break;
      }
    }
    return (word === 0 ? 10 : word > 0 ? 8 : 5) + token.length / 4;
  }
  if (token.length < 3) return null;
  let first = -1;
  let last = -1;
  let j = 0;
  for (let i = 0; i < t.length && j < token.length; i++) {
    if (t[i] === token[j]) {
      if (first === -1) first = i;
      last = i;
      j++;
    }
  }
  if (j < token.length) return null;
  const span = last - first + 1;
  if (span > token.length * 2) return null;
  return 3 - (span - token.length) / token.length;
}

/** Every typed word must match one of the keys. A negative score means no match. */
function score(query: string, item: SearchItem): number {
  const tokens = fold(query).split(/\s+/).filter(Boolean);
  let total = 0;
  for (const token of tokens) {
    let best: number | null = null;
    for (const key of item.keys) {
      const match = matchToken(token, key);
      if (match !== null && (best === null || match > best)) best = match;
    }
    if (best === null) return -1;
    total += best;
  }
  // Several words that appear together, as in a full name, count extra.
  const phrase = tokens.join(" ");
  if (
    tokens.length > 1 &&
    item.keys.some((key) => {
      const folded: string = fold(key);
      return folded.includes(phrase);
    })
  ) {
    total += 6;
  }
  // A name without years prefers the super group to each of its groups.
  if (item.group && !/\d/.test(query)) total -= 2;
  return total;
}

export interface Section {
  type: ItemType;
  label: string;
  items: SearchItem[];
}

/** The best matches of each type, the type with the best match first. */
export function search(items: SearchItem[], query: string, perSection = 5): Section[] {
  const scored = items
    .map((item) => ({ item, score: score(query, item) }))
    .filter((hit) => hit.score >= 0)
    .sort((a, b) => b.score - a.score);
  const best = (type: ItemType) => scored.find((hit) => hit.item.type === type)?.score ?? -1;
  return SECTIONS.map((section) => ({
    ...section,
    items: scored
      .filter((hit) => hit.item.type === section.type)
      .slice(0, perSection)
      .map((hit) => hit.item),
  }))
    .filter((section) => section.items.length > 0)
    .sort((a, b) => best(b.type) - best(a.type));
}
