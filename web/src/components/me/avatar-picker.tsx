import { useMutation, useSuspenseQuery } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { ImageUp, Trash2, Upload } from "lucide-react";
import { useId, useRef, useState } from "react";
import {
  AlertDialog,
  AlertDialogCancel,
  AlertDialogContent,
  AlertDialogDescription,
  AlertDialogFooter,
  AlertDialogHeader,
  AlertDialogTitle,
} from "@/components/ui/alert-dialog";
import { ImagePreview } from "@/components/image-preview";
import { Button } from "@/components/ui/button";
import {
  Dialog,
  DialogContent,
  DialogDescription,
  DialogFooter,
  DialogHeader,
  DialogTitle,
} from "@/components/ui/dialog";
import {
  DropdownMenu,
  DropdownMenuContent,
  DropdownMenuItem,
  DropdownMenuTrigger,
} from "@/components/ui/dropdown-menu";
import { MeService } from "@/gen/gamma/web/v1/me_pb";
import { readImage, userAvatarUrl } from "@/lib/images";
import { useSavedChanges } from "@/lib/query";
import { RpcForm } from "@/lib/rpc-form";
import { useMe, useSession, useSessionUpdatedAt } from "@/lib/session";
import { toast } from "@/lib/toast";
import { refreshAvatar } from "./queries";

const avatarSize = "size-16 sm:size-20";

/**
 * Your avatar is the picker: choose a picture, look at it, then upload it. The menu on the badge
 * can also remove it.
 */
export function AvatarPicker({ hasAvatar }: { hasAvatar: boolean }) {
  const user = useMe();
  const { imageUploadLimitBytes, imageUploadLimitText } = useSession();
  const sessionUpdatedAt = useSessionUpdatedAt();
  const meUpdatedAt = useSuspenseQuery(MeService.method.getMe, {}).dataUpdatedAt;
  const queryClient = useQueryClient();
  const inputId = useId();
  const inputRef = useRef<HTMLInputElement>(null);
  const [chosen, setChosen] = useState<{ data: Uint8Array; file: File }>();
  const [removing, setRemoving] = useState(false);
  // The avatar the last change made, shown until you and the header have loaded again: their
  // answer is never shown in them, as they have no versions (see reloadMe).
  const lastSaves = useSavedChanges<{ avatarVersion: string; hasAvatar: boolean }>({
    version: undefined,
    dataUpdatedAt: Math.min(sessionUpdatedAt, meUpdatedAt),
  });
  const shown = lastSaves.shown ?? { avatarVersion: user.avatarVersion, hasAvatar };

  const upload = useMutation(MeService.method.setAvatar);
  const remove = useMutation(MeService.method.removeAvatar);

  async function uploadChosen() {
    if (!chosen) return;
    const { avatarVersion } = await upload.mutateAsync({ image: chosen.data });
    lastSaves.record({ avatarVersion, hasAvatar: true }, await refreshAvatar(queryClient));
    toast.success("You have uploaded a new avatar");
  }

  async function removeAvatar() {
    const { avatarVersion } = await remove.mutateAsync({});
    lastSaves.record({ avatarVersion, hasAvatar: false }, await refreshAvatar(queryClient));
    toast.success("You have removed your avatar");
  }

  async function choose(file: File | undefined) {
    if (!file) return;
    const image = await readImage(file, imageUploadLimitBytes);
    if (inputRef.current) inputRef.current.value = "";
    if (image.tooLarge) {
      toast.error(`The file is too large. It must be at most ${imageUploadLimitText}.`);
      return;
    }
    setChosen({ data: image.data, file });
  }

  return (
    <div className="relative flex-none">
      <input
        ref={inputRef}
        id={inputId}
        type="file"
        accept="image/jpeg,image/png,image/gif"
        aria-label="Choose a new avatar"
        className="peer sr-only"
        onChange={(event) => void choose(event.target.files?.[0])}
      />
      <label
        htmlFor={inputId}
        className="block cursor-pointer rounded-full peer-focus-visible:outline-2 peer-focus-visible:outline-offset-3 peer-focus-visible:outline-ring hover:brightness-[0.92]"
      >
        <img
          src={userAvatarUrl(user.id, shown.avatarVersion)}
          alt="Me avatar"
          width={80}
          height={80}
          className={`${avatarSize} rounded-full border bg-muted object-cover shadow-card`}
        />
      </label>
      <DropdownMenu>
        <DropdownMenuTrigger asChild>
          <Button
            size="icon-sm"
            className="absolute -right-1 -bottom-1 size-8 rounded-full border-2 border-background bg-foreground text-background shadow-card after:absolute after:-inset-1 hover:bg-foreground/85 sm:size-8 [&_svg:not([class*='size-'])]:size-3.5"
          >
            <ImageUp aria-hidden />
            <span className="sr-only">Change your avatar</span>
          </Button>
        </DropdownMenuTrigger>
        <DropdownMenuContent align="start">
          <DropdownMenuItem onSelect={() => inputRef.current?.click()}>
            <Upload aria-hidden />
            Upload a new avatar
          </DropdownMenuItem>
          {shown.hasAvatar ? (
            <DropdownMenuItem
              variant="destructive"
              onSelect={() => {
                setRemoving(true);
              }}
            >
              <Trash2 aria-hidden />
              Remove avatar
            </DropdownMenuItem>
          ) : null}
        </DropdownMenuContent>
      </DropdownMenu>

      <Dialog
        open={chosen !== undefined}
        onOpenChange={(open) => {
          if (!open) setChosen(undefined);
        }}
      >
        <DialogContent className="sm:max-w-sm">
          {/* The upload can't be called back once sent, so the dialog stays until it is done. */}
          <RpcForm
            className="grid gap-4"
            onSave={uploadChosen}
            onSaved={() => {
              setChosen(undefined);
            }}
          >
            <DialogHeader>
              <DialogTitle>Your new avatar</DialogTitle>
              <DialogDescription>Everyone in Gamma can see it.</DialogDescription>
            </DialogHeader>
            {chosen ? (
              <ImagePreview
                image={chosen.file}
                width={132}
                height={132}
                className="mx-auto rounded-full"
              />
            ) : null}
            <DialogFooter>
              <Button
                variant="secondary"
                onClick={() => {
                  setChosen(undefined);
                }}
              >
                Cancel
              </Button>
              <Button type="submit">Upload avatar</Button>
            </DialogFooter>
          </RpcForm>
        </DialogContent>
      </Dialog>

      <AlertDialog open={removing} onOpenChange={setRemoving}>
        <AlertDialogContent>
          <RpcForm
            className="grid gap-4"
            onSave={removeAvatar}
            onSaved={() => {
              setRemoving(false);
            }}
          >
            <AlertDialogHeader>
              <AlertDialogTitle>Remove your avatar?</AlertDialogTitle>
              <AlertDialogDescription>
                Gamma shows the default avatar instead.
              </AlertDialogDescription>
            </AlertDialogHeader>
            <AlertDialogFooter>
              <AlertDialogCancel>Cancel</AlertDialogCancel>
              <Button type="submit" variant="destructive">
                Remove avatar
              </Button>
            </AlertDialogFooter>
          </RpcForm>
        </AlertDialogContent>
      </AlertDialog>
    </div>
  );
}
