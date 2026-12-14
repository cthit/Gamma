import { useEffect, useSyncExternalStore } from "react";

const LEAVING_MS = 10_000;

export type PostedState = "ready" | "leaving" | "stalled";

let state: PostedState = "ready";
let leaving: ReturnType<typeof setTimeout> | undefined;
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
      setState(onlyAnswers > 0 ? "stalled" : "ready");
    }, LEAVING_MS);
  }
}

export function isPosted(): boolean {
  return state !== "ready";
}

function subscribeToPosted(listener: () => void) {
  postedListeners.add(listener);
  return () => postedListeners.delete(listener);
}

export function useNativeFormPosted(): boolean {
  return useSyncExternalStore(subscribeToPosted, () => state !== "ready");
}

export function useOnlyAnswer(): PostedState {
  useEffect(() => {
    onlyAnswers++;
    return () => {
      onlyAnswers--;
    };
  }, []);
  return useSyncExternalStore(subscribeToPosted, () => state);
}
