import { hasDeparted, onDocumentLeft } from "@/lib/document-left";

export interface Toast {
  id: number;
  kind: "success" | "error";
  text: string;
  reload?: string | undefined;
  action?: { label: string; onClick: () => void } | undefined;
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

export function runToastAction(id: number) {
  const used = toasts.find((toast) => toast.id === id);
  toasts = toasts.filter((toast) => toast.id !== id);
  emit();
  used?.action?.onClick();
}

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

export function shownPage(): string {
  return window.location.pathname;
}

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
  const reload = options.reload === shownPage() ? options.reload : undefined;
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

export const toast = {
  success: (text: string, options?: Pick<Toast, "action" | "onDismiss">) => {
    show("success", text, options);
  },
  error: (text: string, options?: { reload?: string | undefined }) => {
    show("error", text, options);
  },
};

export function subscribeToToasts(listener: () => void) {
  listeners.add(listener);
  return () => listeners.delete(listener);
}

export function currentToasts(): readonly Toast[] {
  return toasts;
}
