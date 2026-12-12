import type { AlumniLink } from "@/gen/gamma/web/v1/groups_pb";

export function hasPendingSuggestion({ status }: AlumniLink) {
  return status.case === "suggestion" && !status.value.dismissed;
}

export function isAlumni(type: string) {
  return type.toLowerCase() === "alumni";
}

export function superGroupFields<T extends { type: string; alumniOf: string }>(state: T) {
  return isAlumni(state.type) ? state : { ...state, alumniOf: "" };
}

export function superGroupEdit<T extends { type: string; alumniOf: string }>(
  state: T,
  loadedAlumniOf: string,
) {
  const { alumniOf, ...fields } = superGroupFields(state);
  return alumniOf === loadedAlumniOf ? fields : { ...fields, alumniOf };
}
