import { CircleAlert, CircleCheck, RefreshCw, X } from "lucide-react";
import { useRouter } from "@tanstack/react-router";
import { useEffect, useSyncExternalStore } from "react";
import { Button } from "@/components/ui/button";
import {
  currentToasts,
  dismissReloadToasts,
  dismissToast,
  runToastAction,
  subscribeToToasts,
} from "@/lib/toast";
import { cn } from "@/lib/utils";

/** Shows the toasts of lib/toast.ts. They float above the page and never move it. */
export function Toaster() {
  const current = useSyncExternalStore(subscribeToToasts, currentToasts, currentToasts);
  const router = useRouter();
  // A toast that offers to reload a page is about that page, so it goes when another page shows,
  // and so does one with an action, which is about the page it was shown on.
  useEffect(
    () =>
      router.subscribe("onResolved", (event) => {
        dismissReloadToasts(event.toLocation.pathname);
      }),
    [router],
  );
  return (
    <div
      aria-live="polite"
      className="pointer-events-none fixed inset-x-4 bottom-4 z-[60] flex flex-col items-end gap-2 sm:left-auto sm:w-96"
    >
      {current.map((item) => (
        <div
          key={item.id}
          role="alert"
          className={cn(
            "pointer-events-auto flex w-full animate-in items-start gap-3 rounded-lg border bg-popover p-4 text-sm shadow-overlay fade-in slide-in-from-bottom-2",
            item.kind === "error" ? "border-destructive/40" : "border-primary/40",
          )}
        >
          {item.kind === "error" ? (
            <CircleAlert aria-hidden className="mt-0.5 size-4 shrink-0 text-destructive-text" />
          ) : (
            <CircleCheck aria-hidden className="mt-0.5 size-4 shrink-0 text-primary-text" />
          )}
          <span className="grow">{item.text}</span>
          {item.reload !== undefined ? (
            <Button
              size="sm"
              variant="secondary"
              onClick={() => {
                window.location.reload();
              }}
            >
              <RefreshCw aria-hidden />
              Reload
            </Button>
          ) : null}
          {item.action ? (
            <Button
              size="sm"
              variant="secondary"
              onClick={() => {
                runToastAction(item.id);
              }}
            >
              {item.action.label}
            </Button>
          ) : null}
          <button
            type="button"
            className="-m-1 rounded p-1 text-muted-foreground hover:text-foreground"
            onClick={() => {
              dismissToast(item.id);
            }}
          >
            <X aria-hidden className="size-4" />
            <span className="sr-only">Dismiss</span>
          </button>
        </div>
      ))}
    </div>
  );
}
