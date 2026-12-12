import { useQuery } from "@connectrpc/connect-query";
import {
  SearchService,
  type GetSearchIndexResponse,
  type SearchPerson,
} from "@/gen/gamma/web/v1/search_pb";

export function useSearchIndex(enabled = true) {
  return useQuery(SearchService.method.getSearchIndex, {}, { enabled, staleTime: 5 * 60_000 });
}

export type SearchIndex = GetSearchIndexResponse;

export function fold(text: string): string {
  return text
    .normalize("NFD")
    .replace(/\p{M}+/gu, "")
    .toLowerCase();
}

export function words(text: string): string[] {
  return fold(text)
    .split(/[\s\-_.'’@()]+/)
    .filter(Boolean);
}

export function matches(query: string, text: string, cid = ""): boolean {
  const tokens = words(query);
  const own = words(text);
  const foldedCid: string = fold(cid);
  return tokens.every(
    (token) => foldedCid.includes(token) || own.some((word) => word.startsWith(token)),
  );
}

export function matchesPerson(query: string, person: SearchPerson): boolean {
  return matches(query, `${person.nick} ${person.firstName} ${person.lastName}`, person.cid);
}
