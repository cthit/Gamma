import { useEffect, useState, type ComponentProps } from "react";
import { useBusyScope, type ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";

/**
 * A form that saves through Gamma's API. Put everything that belongs to the form inside it, its
 * Cancel or Close and its footer of buttons included: from the submit until the whole save is done,
 * loading again what it changed included, all of it is disabled, so nothing the user changes
 * meanwhile is left unsaved without a word, and the form can't be closed, opened again and closed
 * by the save that is still going on. Submitting it again meanwhile, with a double click or a
 * second Enter, does nothing.
 *
 * The save is an action of the busy scope the form is in, such as its card's (see lib/busy.ts),
 * or of a scope of its own: the other actions of the scope are disabled while it saves, and it
 * while they run.
 *
 * `onSave` saves what the form holds, and settles once the save is done or has failed. It is told
 * what every action is (see ActionContext), to lead the user elsewhere afterwards with its `leadTo`
 * only while they are still where they saved. A failed call of a mutation is told by the
 * MutationCache, or shown by the form from the mutation's error (see lib/failures.ts); anything
 * else that it throws is told here, wherever the user is by then.
 *
 * `onSaved` runs once the save is done, only while this form is still on the page and the user
 * hasn't started to go elsewhere (see ActionContext's shown): what ends the form, such as closing
 * it, applies to the save that started it and never to a form opened since.
 *
 * After a refused save, the focus goes to the first field that the form shows as invalid, or else
 * back to the button that submitted it, unless the user has moved it elsewhere meanwhile.
 */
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
  // The form and the button that submitted it, after a refused save, until the focus is back.
  const [refused, setRefused] = useState<{
    form: HTMLFormElement;
    submitter: HTMLElement | null;
  }>();

  useEffect(() => {
    if (refused === undefined || scope.busy) {
      return;
    }
    // After the form is enabled again, and after what the mutation's error shows, such as the
    // errors of fields: TanStack Query tells its components that in a task that was queued first.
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
        // The submit of a form in a dialog that this form holds reaches here too.
        if (event.target !== event.currentTarget) {
          return;
        }
        event.preventDefault();
        const submitter =
          event.nativeEvent instanceof SubmitEvent ? event.nativeEvent.submitter : null;
        void save(event.currentTarget, submitter);
      }}
    >
      {/* Disables everything in the form while it saves, but lays nothing out itself. */}
      <BusyScope scope={scope}>{children}</BusyScope>
    </form>
  );
}

/** Moves the focus after a refused save: see RpcForm. */
function focusAfterRefusal(form: HTMLFormElement, submitter: HTMLElement | null) {
  if (!form.isConnected) {
    return;
  }
  const active = document.activeElement;
  if (active !== null && active !== document.body && !form.contains(active)) {
    // The user has moved on.
    return;
  }
  const invalid = form.querySelector<HTMLElement>('[aria-invalid="true"]:not(:disabled)');
  const button =
    submitter !== null && form.contains(submitter)
      ? submitter
      : form.querySelector<HTMLElement>('[type="submit"]');
  (invalid ?? button)?.focus();
}
