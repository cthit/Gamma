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
