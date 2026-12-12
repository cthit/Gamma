import { useEffect, useState, type ComponentProps } from "react";
import { useBusyScope, type ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";

export function RpcForm({
  onSave,
  onSaved,
  children,
  ...props
}: Omit<ComponentProps<"form">, "onSubmit" | "aria-busy"> & {
  onSave: (form: HTMLFormElement, context: ActionContext) => Promise<unknown>;
  onSaved?: (() => void) | undefined;
}) {
  const scope = useBusyScope();
  const [refused, setRefused] = useState<{
    form: HTMLFormElement;
    submitter: HTMLElement | null;
  }>();

  useEffect(() => {
    if (refused === undefined || scope.busy) {
      return;
    }
    const timeout = window.setTimeout(() => {
      setRefused(undefined);
      focusAfterRefusal(refused.form, refused.submitter);
    });
    return () => {
      window.clearTimeout(timeout);
    };
  }, [refused, scope.busy]);

  async function save(form: HTMLFormElement, submitter: HTMLElement | null) {
    const result = await scope.run(async (context) => {
      await onSave(form, context);
      if (form.isConnected && context.shown()) {
        onSaved?.();
      }
    });
    if (result === "failed") {
      setRefused({ form, submitter });
    }
  }

  return (
    <form
      {...props}
      aria-busy={scope.busy || undefined}
      onSubmit={(event) => {
        if (event.target !== event.currentTarget) {
          return;
        }
        event.preventDefault();
        const submitter =
          event.nativeEvent instanceof SubmitEvent ? event.nativeEvent.submitter : null;
        void save(event.currentTarget, submitter);
      }}
    >
      <BusyScope scope={scope}>{children}</BusyScope>
    </form>
  );
}

function focusAfterRefusal(form: HTMLFormElement, submitter: HTMLElement | null) {
  if (!form.isConnected) {
    return;
  }
  const active = document.activeElement;
  if (active !== null && active !== document.body && !form.contains(active)) {
    return;
  }
  const invalid = form.querySelector<HTMLElement>('[aria-invalid="true"]:not(:disabled)');
  const button =
    submitter !== null && form.contains(submitter)
      ? submitter
      : form.querySelector<HTMLElement>('[type="submit"]');
  (invalid ?? button)?.focus();
}
