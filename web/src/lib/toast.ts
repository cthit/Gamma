import { hasDeparted, onDocumentLeft } from "@/lib/document-left";

export interface Toast {
  id: number;
  kind: "success" | "error";
  text: string;
  /**
   * The path of the page to offer to reload, for changes that someone else made meanwhile: the
   * page the failed call was made from. It is only shown on that page, and stays until it is
   * dismissed or another page is shown, as it is about the page.
   */
  reload?: string | undefined;
  /**
   * A button that does something about the message, such as going back to a page. The toast stays
   * until it is used or dismissed, or another page is shown. It never holds a secret, which the
   * messages would keep for as long as they are shown: it looks up what it needs, while that is
   * still kept (see handOverLater in components/clients/one-time-credentials.ts).
   */
  action?: { label: string; onClick: () => void } | undefined;
  /** Told once the toast is gone without its action being used. */
  onDismiss?: (() => void) | undefined;
}

let toasts: Toast[] = [];
let nextId = 1;
const listeners = new Set<() => void>();

function emit() {
  for (const listener of listeners) listener();
}

export function dismissToast(id: number) {
  const dismissed = toasts.filter((toast) => toast.id === id);
  toasts = toasts.filter((toast) => toast.id !== id);
  emit();
  for (const toast of dismissed) {
    toast.onDismiss?.();
  }
}

/** Uses the action of a toast, which is then gone. */
export function runToastAction(id: number) {
  const used = toasts.find((toast) => toast.id === id);
  toasts = toasts.filter((toast) => toast.id !== id);
  emit();
  used?.action?.onClick();
}

/**
 * Dismisses the toasts that are about another page than `path`, the page shown now: those that
 * offer to reload another page, and those with an action, which are about the page they were shown
 * on.
 */
export function dismissReloadToasts(path: string) {
  const other = (toast: Toast) =>
    (toast.reload !== undefined && toast.reload !== path) || toast.action !== undefined;
  const dismissed = toasts.filter(other);
  if (dismissed.length > 0) {
    toasts = toasts.filter((toast) => !other(toast));
    emit();
    for (const toast of dismissed) {
      toast.onDismiss?.();
    }
  }
}

/**
 * The path of the page shown now. A call takes it before it is made, to offer to reload that page
 * if it fails: the user may have gone to another page by then.
 */
export function shownPage(): string {
  return window.location.pathname;
}

// The messages are forgotten as the document is left, with whatever their actions hold, and none
// is shown afterwards (see lib/document-left.ts). They are not dismissed: nothing is told of them.
onDocumentLeft(() => {
  toasts = [];
  emit();
});

function show(
  kind: Toast["kind"],
  text: string,
  options: Pick<Toast, "reload" | "action" | "onDismiss"> = {},
) {
  if (hasDeparted()) {
    return;
  }
  // A call made from a page that is no longer shown still says what went wrong, such as a save
  // that failed, but doesn't offer to reload another page than the one shown. It goes like any
  // other message.
  const reload = options.reload === shownPage() ? options.reload : undefined;
  // The same message twice at once says nothing more, such as a failure that both the page and the
  // call it made tell.
  if (
    toasts.some((shown) => shown.kind === kind && shown.text === text && shown.reload === reload)
  ) {
    return;
  }
  const toast: Toast = { ...options, id: nextId++, kind, text, reload };
  const dropped = [toast, ...toasts].slice(4);
  toasts = [toast, ...toasts].slice(0, 4);
  emit();
  for (const gone of dropped) {
    gone.onDismiss?.();
  }
  if (reload === undefined && options.action === undefined) {
    setTimeout(() => {
      dismissToast(toast.id);
    }, 7000);
  }
}

/** Short messages after something happened. They float above the page and never move it. */
export const toast = {
  success: (text: string, options?: Pick<Toast, "action" | "onDismiss">) => {
    show("success", text, options);
  },
  /**
   * `reload` is the path of the page that made the failed call, to offer to reload it while it is
   * shown.
   */
  error: (text: string, options?: { reload?: string | undefined }) => {
    show("error", text, options);
  },
};

export function subscribeToToasts(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

/** The toasts shown, newest first. A new array whenever they change. */
export function currentToasts(): readonly Toast[] {
  return toasts;
}
