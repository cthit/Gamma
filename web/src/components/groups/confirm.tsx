import type { ReactNode } from "react";
import { useBusyScope, type ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import {
  AlertDialog,
  AlertDialogAction,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
  AlertDialogTrigger,
} from "@/components/ui/alert-dialog";

/**
 * A button for something that can't be undone, such as deleting, which asks first. What it does is
 * an action of the busy scope the button is in (see lib/busy.ts), such as its card's, which
 * disables the button meanwhile.
 */
export function ConfirmAction({
  title,
  description,
  action,
  onConfirm,
  children,
}: {
  title: string;
  description: ReactNode;
  /** The label of the button that does it, such as "Delete". */
  action: string;
  onConfirm: (context: ActionContext) => Promise<unknown>;
  /** The button that opens the question. */
  children: ReactNode;
}) {
  const scope = useBusyScope();
  return (
    <AlertDialog>
      <BusyScope scope={scope}>
        <AlertDialogTrigger asChild>{children}</AlertDialogTrigger>
      </BusyScope>
      <AlertDialogContent>
        <AlertDialogHeader>
          <AlertDialogTitle>{title}</AlertDialogTitle>
          <AlertDialogDescription>{description}</AlertDialogDescription>
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel>Cancel</AlertDialogCancel>
          <AlertDialogAction
            variant="destructive"
            onClick={() => {
              void scope.run(onConfirm);
            }}
          >
            {action}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
