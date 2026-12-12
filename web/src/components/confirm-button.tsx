import type { ReactNode } from "react";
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
import { Button } from "@/components/ui/button";
import { useBusyScope, type ActionContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";

/**
 * A button that asks before it does something that can't be undone, such as signing out. What it
 * does is an action of the busy scope the button is in (see lib/busy.ts), such as its card's.
 */
export function ConfirmButton({
  children,
  title,
  description,
  confirm,
  action,
  disabled,
  variant = "destructive",
  triggerVariant,
  size,
}: {
  children: ReactNode;
  title: ReactNode;
  description?: ReactNode;
  confirm: string;
  action: (context: ActionContext) => Promise<unknown>;
  disabled?: boolean;
  variant?: "default" | "destructive" | "secondary";
  triggerVariant?: "danger" | "secondary";
  size?: "default" | "sm";
}) {
  const scope = useBusyScope();
  return (
    <AlertDialog>
      <BusyScope scope={scope}>
        <AlertDialogTrigger asChild>
          <Button
            variant={triggerVariant ?? (variant === "destructive" ? "danger" : variant)}
            size={size}
            disabled={disabled}
          >
            {children}
          </Button>
        </AlertDialogTrigger>
      </BusyScope>
      <AlertDialogContent className="max-h-[calc(100dvh-2rem)] overflow-y-auto">
        <AlertDialogHeader>
          <AlertDialogTitle className="break-words">{title}</AlertDialogTitle>
          {description ? <AlertDialogDescription>{description}</AlertDialogDescription> : null}
        </AlertDialogHeader>
        <AlertDialogFooter>
          <AlertDialogCancel variant="secondary">Cancel</AlertDialogCancel>
          <AlertDialogAction
            variant={variant}
            onClick={() => {
              void scope.run(action);
            }}
          >
            {confirm}
          </AlertDialogAction>
        </AlertDialogFooter>
      </AlertDialogContent>
    </AlertDialog>
  );
}
