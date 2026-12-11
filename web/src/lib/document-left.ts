/*
 * The app never lives on in a document that the browser keeps. A browser may keep a document that
 * is left, such as for another site or for a page that Gamma sends the user to, in its back-forward
 * cache, as it was when left, and show it again with the back button: its memory, and the page on
 * the screen, with what it showed once, such as a new api key token, and whatever was under way,
 * such as an action that waited for the page to be left. Gamma's `Cache-Control: no-store` doesn't
 * reliably keep it out.
 *
 * So as the document is hidden for good (`pagehide`), which the browser sends only once it has
 * committed to leaving, the app has departed, for good: every call that is still under way is
 * aborted, so no answer arrives, and the app is torn down at once, before the browser goes on to
 * keep it. Everything that registered with onDocumentLeft forgets what it holds, such as React's
 * root, which takes the page off the screen, TanStack Query's and Router's caches (see main.tsx),
 * the messages shown and what was handed over to be shown once. Whatever still runs afterwards,
 * such as the rest of an action whose call was aborted, checks hasDeparted and keeps nothing.
 * Should the browser show the document again all the same (`pageshow`, persisted), it is loaded
 * again, so that it never runs on the state it was left with.
 */

const teardowns: (() => void)[] = [];
let departed = false;
const departure = new AbortController();

/**
 * Aborted as the document is left (see above): every call of the transport is made with it, so
 * that none of them is answered once the app has departed.
 */
export const departureSignal: AbortSignal = departure.signal;

/**
 * Whether the document has been left (see above). Once it has, it stays so: anything that still
 * runs keeps nothing, tells nothing and hands nothing over.
 */
export function hasDeparted(): boolean {
  return departed;
}

/** Calls `teardown` as the document is left (see above). Nothing of the app runs after it. */
export function onDocumentLeft(teardown: () => void): void {
  teardowns.push(teardown);
}

window.addEventListener("pagehide", () => {
  if (departed) {
    return;
  }
  // First, so that whatever runs from here on, the aborted calls' own code included, sees it.
  departed = true;
  departure.abort();
  for (const teardown of teardowns) {
    try {
      teardown();
    } catch (error) {
      // The others must forget what they hold all the same.
      reportError(error);
    }
  }
});

window.addEventListener("pageshow", (event) => {
  if (event.persisted) {
    window.location.reload();
  }
});
