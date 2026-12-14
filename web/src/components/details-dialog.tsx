import type { ReactNode } from "react";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";

export function DetailsDialog({ title, children }: { title: string; children: ReactNode }) {
  return (
    <Dialog>
      <DialogTrigger asChild>
        <Button
          variant="link"
          className="h-auto max-w-full justify-start text-left whitespace-normal"
        >
          {title}
        </Button>
      </DialogTrigger>
      <DialogContent className="max-h-[calc(100dvh-2rem)] overflow-y-auto">
        <DialogHeader>
          <DialogTitle className="pr-5">{title}</DialogTitle>
        </DialogHeader>
        <DialogDescription asChild>
          <div className="grid gap-3 text-left">{children}</div>
        </DialogDescription>
        <DialogFooter showCloseButton />
      </DialogContent>
    </Dialog>
  );
}
