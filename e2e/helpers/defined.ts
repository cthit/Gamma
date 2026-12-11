/** A value the test needs to go on. Fails the test where it is missing. */
export function defined<T>(value: T | null | undefined, what: string): T {
  if (value === null || value === undefined) {
    throw new Error(`Expected ${what}`);
  }
  return value;
}
