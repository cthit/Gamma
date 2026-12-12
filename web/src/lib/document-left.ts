const teardowns: (() => void)[] = [];
let departed = false;
const departure = new AbortController();

export const departureSignal: AbortSignal = departure.signal;

export function hasDeparted(): boolean {
  return departed;
}

export function onDocumentLeft(teardown: () => void): void {
  teardowns.push(teardown);
}

export function leaveDocument() {
  if (departed) {
    return;
  }
  departed = true;
  departure.abort();
  for (const teardown of teardowns) {
    try {
      teardown();
    } catch (error) {
      reportError(error);
    }
  }
}

window.addEventListener("pagehide", leaveDocument);

window.addEventListener("pageshow", (event) => {
  if (event.persisted) {
    window.location.reload();
  }
});
