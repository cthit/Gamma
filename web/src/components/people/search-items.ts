import { postsBy } from "@/components/groups/posts";
import { directoryLinks, accountLinks, adminLinks } from "@/components/navigation";
import type { LucideIcon } from "lucide-react";
import type { SearchGroup } from "@/gen/gamma/web/v1/search_pb";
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
  | { kind: "avatar"; id: string; version: string; name: string }
  | { kind: "patch" | "banner"; id: string; version: string; old: boolean }
  | { kind: "icon"; text: string }
  | { kind: "page"; icon: LucideIcon };

export interface SearchItem {
  key: string;
  type: ItemType;
  path: string;
  title: string;
  sub: string;
  keys: string[];
  thumb: Thumb;
  group?: boolean;
}

const PAGES: [string, string, string[]][] = [
  ["Make a client", "/my-clients/create", ["new client", "oauth", "developer"]],
  ["User agreement", "/user-agreement", ["terms", "gdpr"]],
  ["Delete your account", "/delete-your-account", ["remove", "gdpr"]],
];

const ADMIN: [string, string, string[]][] = [
  ["Create user", "/users/create", ["new user", "account"]],
  ["New super group", "/super-groups/create", ["create super group", "committee"]],
  ["New group", "/groups/create", ["create group", "new year"]],
  ["New post", "/posts/create", ["create post"]],
  ["New official client", "/clients/create", ["oauth", "create client"]],
  ["New api key", "/api-keys/create", ["token", "create api key"]],
];

export const QUICK = ["page:/", "page:/users", "page:/groups", "page:/me/security"];

const enc = encodeURIComponent;
const yy = (year: number) => String(year % 100).padStart(2, "0");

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
    postsBy(group.members, (member) => member.userId)
      .map(({ id }) => people.get(id)?.nick)
      .filter(Boolean)
      .join(", ");

  const now = new Map<string, string[]>();
  for (const superGroup of index.superGroups) {
    const latest = superGroup.groups[0];
    if (!latest || superGroup.type === "alumni") continue;
    for (const { id, posts: assignments } of postsBy(latest.members, (member) => member.userId)) {
      const positions = assignments.map(({ postId }) => posts.get(postId)?.enName).filter(Boolean);
      const summary = [...positions, superGroup.name].join(", ");
      now.set(id, [...(now.get(id) ?? []), summary]);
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
      thumb: { kind: "avatar", id: person.id, version: person.avatarVersion, name },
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
            id: latest.id,
            version: latest.avatarVersion,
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
          id: group.id,
          version: group.bannerVersion,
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
  for (const { label, to, aliases, icon } of [...directoryLinks, ...accountLinks]) {
    items.push(page("pages", label, to, aliases, icon));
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
    for (const { label, to, aliases, icon } of adminLinks) {
      items.push(page("admin", label, to, aliases, icon));
    }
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

function page(
  type: "pages" | "admin",
  title: string,
  path: string,
  keys: string[],
  icon?: LucideIcon,
): SearchItem {
  return {
    key: `${type === "admin" ? "admin" : "page"}:${path}`,
    type,
    path,
    title,
    sub: "",
    keys: [title, ...keys],
    thumb: icon ? { kind: "page", icon } : { kind: "icon", text: type === "admin" ? ">" : "/" },
  };
}

const WORD_START = /[\s\-_.'’@(/]/;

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
  if (item.group && !/\d/.test(query)) total -= 2;
  return total;
}

export interface Section {
  type: ItemType;
  label: string;
  items: SearchItem[];
}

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
