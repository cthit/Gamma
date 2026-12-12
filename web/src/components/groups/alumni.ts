/** Super groups of the type alumni are groups of the past. */
export function isAlumni(type: string) {
  return type.toLowerCase() === "alumni";
}

export function superGroupFields<T extends { type: string; alumniOf: string }>(state: T) {
  return isAlumni(state.type) ? state : { ...state, alumniOf: "" };
}
