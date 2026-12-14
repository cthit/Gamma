import { defaultParseSearch, useRouter } from "@tanstack/react-router";
import { useEffect, useState } from "react";

export interface PeopleFilters {
  q?: string;
  sort?: "firstName" | "lastName";
  group?: string;
}

export interface GroupFilters {
  q?: string;
  type?: string;
}

declare module "@tanstack/react-router" {
  interface HistoryState {
    peopleFilters?: PeopleFilters;
    groupFilters?: GroupFilters;
  }
}

function directoryQuery(value: unknown) {
  const text = textField(value);
  return text.includes("@") ? "" : text;
}

export function useDirectoryQuery(initial?: string) {
  const { history } = useRouter();
  const [query, setQuery] = useState(initial ?? "");
  useEffect(() => {
    const path = history.location.pathname;
    return history.subscribe(({ action, location }) => {
      if (action.type === "REPLACE" || location.pathname !== path) return;
      const filters = defaultParseSearch(location.search);
      setQuery("q" in filters ? directoryQuery(filters.q) : "");
    });
  }, [history]);
  return [query, setQuery] as const;
}

function textField(value: unknown) {
  return typeof value === "string" ? value.trim() : "";
}

export function peopleFilters(input: Record<string, unknown>): PeopleFilters {
  const q = directoryQuery(input["q"]);
  const group = textField(input["group"]);
  const sort = input["sort"];
  return {
    ...(q && { q }),
    ...(group && { group }),
    ...(sort === "firstName" || sort === "lastName" ? { sort } : {}),
  };
}

export function groupFilters(input: Record<string, unknown>): GroupFilters {
  const q = directoryQuery(input["q"]);
  const type = textField(input["type"]);
  return { ...(q && { q }), ...(type && { type }) };
}
