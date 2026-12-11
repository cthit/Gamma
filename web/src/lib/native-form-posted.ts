import { useEffect, useSyncExternalStore } from "react";

/**
 * How long the forms wait for the browser to leave the page after one is posted, before they can be
 * posted again, for when the page stays, such as when the user stopped it from loading.
 */
const LEAVING_MS = 10_000;

/**
 * Whether one of the page's NativeForms was posted: `ready` when none was, `leaving` while the
 * browser leaves the page, and `stalled` when it is still shown after waiting, on a page whose
 * answers may only be posted once (see useOnlyAnswer). It is one for all of the page's forms, as
 * they are all answers to the page: once one is posted, none of them can be.
 */
export type PostedState = "ready" | "leaving" | "stalled";

let state: PostedState = "ready";
let leaving: ReturnType<typeof setTimeout> | undefined;
/** How many shown parts of the page have answers that may only be posted once. */
let onlyAnswers = 0;
const postedListeners = new Set<() => void>();

function setState(value: PostedState) {
  state = value;
  for (const listener of postedListeners) listener();
}

export function setPosted(value: boolean) {
  clearTimeout(leaving);
  setState(value ? "leaving" : "ready");
  if (value) {
    leaving = setTimeout(() => {
      // Another post of the forms that may be posted again is harmless, such as a code that the
      // first post used up, which Gamma refuses. Answers that may only be posted once stay locked
      // while the first may still reach Gamma: the page says to reload it instead.
      setState(onlyAnswers > 0 ? "stalled" : "ready");
    }, LEAVING_MS);
  }
}

/** Whether one of the page's NativeForms was posted, as the form is submitted. */
export function isPosted(): boolean {
  return state !== "ready";
}

function subscribeToPosted(listener: () => void) {
  postedListeners.add(listener);
  return () => postedListeners.delete(listener);
}

/**
 * Whether a NativeForm of the page was posted, while the browser leaves the page. Disable the
 * forms' buttons with it, such as when a page has a form for each answer.
 */
export function useNativeFormPosted(): boolean {
  return useSyncExternalStore(subscribeToPosted, () => state !== "ready");
}

/**
 * For a page whose answers conflict, such as authorizing a client or denying it: once one is
 * posted, none can be posted again for as long as the page is shown, also when the browser hasn't
 * left it after waiting, since the first answer may still reach Gamma. Then it is `stalled`, and
 * the page offers to reload instead.
 */
export function useOnlyAnswer(): PostedState {
  useEffect(() => {
    onlyAnswers++;
    return () => {
      onlyAnswers--;
    };
  }, []);
  return useSyncExternalStore(subscribeToPosted, () => state);
}
