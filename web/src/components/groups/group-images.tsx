import { Code } from "@connectrpc/connect";
import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery, type QueryClient } from "@tanstack/react-query";
import { useId, useState } from "react";
import { ConfirmAction } from "@/components/groups/confirm";
import { groupQuery, invalidateGroups } from "@/components/groups/queries";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import {
  GroupImageKind,
  GroupsService,
  type GetGroupResponse,
  type Group,
} from "@/gen/gamma/web/v1/groups_pb";
import { everyFailureShownInPlace } from "@/lib/failures";
import { FieldError } from "@/lib/forms";
import { groupAvatarUrl, groupBannerUrl } from "@/lib/images";
import { showSaved, useSavedChanges, type Saved } from "@/lib/query";
import { errorMessage, hasCode } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useSession } from "@/lib/session";
import { cn } from "@/lib/utils";

/** What differs between a group's avatar and its banner. */
const kinds = {
  avatar: {
    title: "Group avatar",
    imageKind: GroupImageKind.AVATAR,
    choose: "Choose a new avatar",
    removeQuestion: "Remove the avatar?",
    remove: "Remove avatar",
    upload: "Upload avatar",
    width: 160,
    height: 160,
    className: "size-40 rounded-full",
    hasOwn: (group: Group) => group.hasAvatar,
    version: (group: Group) => group.avatarVersion,
    src: groupAvatarUrl,
  },
  banner: {
    title: "Group banner",
    imageKind: GroupImageKind.BANNER,
    choose: "Choose a new banner",
    removeQuestion: "Remove the banner?",
    remove: "Remove banner",
    upload: "Upload banner",
    width: 800,
    height: 200,
    className: "aspect-[4/1] w-full rounded-lg",
    hasOwn: (group: Group) => group.hasBanner,
    version: (group: Group) => group.bannerVersion,
    src: groupBannerUrl,
  },
} as const;

type ImageKind = keyof typeof kinds;

/**
 * Shows a change of one of the group's images that the signed in user made at once (see showSaved),
 * and loads everything that shows groups again, which the returned promise waits for. The change
 * answers with the version it gave the group, and a group loaded at the version right before
 * differs from it only in this image: that one takes the new image and version, so that an admin's
 * edit of the group started from it isn't refused for the change. A group loaded at another
 * version is left to load again: the card shows the image meanwhile, from what this returns.
 */
function showSavedImage(
  queryClient: QueryClient,
  groupId: string,
  kind: ImageKind,
  image: SavedImage,
  groupVersion: number | undefined,
): { saved: Saved; loaded: Promise<void> } {
  const change: Partial<Group> =
    kind === "avatar"
      ? { avatarVersion: image.version, hasAvatar: image.hasOwn }
      : { bannerVersion: image.version, hasBanner: image.hasOwn };
  const { saved } = showSaved<GetGroupResponse>(
    queryClient,
    groupQuery(groupId).queryKey,
    groupVersion === undefined
      ? undefined
      : {
          kind: "change",
          version: (data) => data.group?.version,
          saved: groupVersion,
          patch: (data) =>
            data.group
              ? {
                  ...data,
                  group: { ...data.group, ...change, version: groupVersion },
                  admin: data.admin && { ...data.admin, version: groupVersion },
                }
              : data,
        },
    { invalidate: false },
  );
  return { saved, loaded: invalidateGroups(queryClient) };
}

/** An image of a group as a change made it. */
interface SavedImage {
  version: string;
  hasOwn: boolean;
}

/**
 * The image a card shows: the one the card's newest change made until the group shows it or
 * something newer, or else the group's.
 */
function useShownImage(group: Group, kind: ImageKind) {
  const { dataUpdatedAt } = useSuspenseQuery(groupQuery(group.id));
  const { shown, record } = useSavedChanges<SavedImage>({ version: group.version, dataUpdatedAt });
  const image: SavedImage = shown ?? {
    version: kinds[kind].version(group),
    hasOwn: kinds[kind].hasOwn(group),
  };
  return { image, record };
}

/**
 * Changing a group's avatar or banner, for admins and the group's members. Gamma checks the size
 * and reads the type from the file itself; the browser checks the size first, so a file that is
 * too large is never sent.
 *
 * `onSaved` is told the version that a change of the image gave the group, which differs from the
 * version right before only in the image.
 */
export function GroupImageCard({
  group,
  kind,
  onSaved,
}: {
  group: Group;
  kind: ImageKind;
  onSaved: (groupVersion: number) => void;
}) {
  const id = useId();
  const texts = kinds[kind];
  const queryClient = useQueryClient();
  const session = useSession();
  const { image, record } = useShownImage(group, kind);
  const [file, setFile] = useState<File>();
  // A file that is too large, which is never sent.
  const [tooLarge, setTooLarge] = useState(false);
  // Shows its failures under the file while the card is on the page.
  const setImage = useMutation(GroupsService.method.setGroupImage, {
    meta: everyFailureShownInPlace,
  });
  const tooLargeText = `The file is too large. It must be at most ${session.imageUploadLimitText}.`;
  const error = tooLarge
    ? tooLargeText
    : setImage.error
      ? hasCode(setImage.error, Code.ResourceExhausted)
        ? tooLargeText
        : errorMessage(setImage.error)
      : undefined;

  function choose(input: HTMLInputElement) {
    const chosen = input.files?.[0];
    setTooLarge(false);
    setImage.reset();
    setFile(undefined);
    if (!chosen) return;
    // The limit is on the input itself, like the size limit of any form control.
    const limit = input.dataset["maxSize"];
    if (limit !== undefined && chosen.size > Number(limit)) {
      setTooLarge(true);
      return;
    }
    setFile(chosen);
  }

  /** Uploads the chosen file, and shows it here and wherever the group is shown. */
  async function upload(form: HTMLFormElement) {
    if (!file) return;
    const saved = await setImage.mutateAsync({
      groupId: group.id,
      kind: texts.imageKind,
      image: new Uint8Array(await file.arrayBuffer()),
    });
    onSaved(saved.groupVersion);
    setFile(undefined);
    form.reset();
    const shown = { version: saved.version, hasOwn: true };
    const { saved: made, loaded } = showSavedImage(
      queryClient,
      group.id,
      kind,
      shown,
      saved.groupVersion,
    );
    record(shown, made);
    await loaded;
  }

  // The card is a busy scope: uploading and removing are done one at a time.
  return (
    <RpcForm onSave={upload}>
      <Card>
        <CardHeader>
          <CardTitle>{texts.title}</CardTitle>
        </CardHeader>
        <CardContent className="items-center">
          <img
            src={texts.src(group.id, image.version)}
            alt={texts.title}
            width={texts.width}
            height={texts.height}
            className={cn("border bg-muted object-cover", texts.className)}
          />
          <div className="flex w-full max-w-96 flex-col gap-2">
            <label htmlFor={`${id}-file`} className="text-sm leading-5 font-medium">
              {texts.choose}
            </label>
            <input
              id={`${id}-file`}
              type="file"
              accept="image/jpeg,image/png,image/gif"
              data-max-size={session.imageUploadLimitBytes.toString()}
              aria-invalid={error ? true : undefined}
              aria-describedby={error ? `${id}-error` : undefined}
              onChange={(event) => {
                choose(event.currentTarget);
              }}
              className="w-full cursor-pointer rounded-md border border-dashed border-input bg-muted p-2 text-sm text-muted-foreground file:mr-3 file:cursor-pointer file:rounded-sm file:border file:border-border-strong file:bg-card file:px-3 file:py-1 file:font-medium file:text-foreground hover:file:bg-muted"
            />
            {error ? (
              <div role="alert">
                <FieldError id={`${id}-error`}>{error}</FieldError>
              </div>
            ) : null}
          </div>
        </CardContent>
        <CardFooter>
          {image.hasOwn ? (
            <RemoveImageButton group={group} kind={kind} onSaved={onSaved} onShown={record} />
          ) : null}
          <Button type="submit" disabled={file === undefined}>
            {texts.upload}
          </Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

/**
 * Removes the group's own image, after asking. The group gets the default one instead. It is an
 * action of the card's form, which is disabled meanwhile, and disables it while it saves.
 */
function RemoveImageButton({
  group,
  kind,
  onSaved,
  onShown,
}: {
  group: Group;
  kind: ImageKind;
  onSaved: (groupVersion: number) => void;
  /** Told the image the removal made, to show until the group shows it. */
  onShown: (image: SavedImage, saved: Saved) => void;
}) {
  const queryClient = useQueryClient();
  const removeImage = useMutation(GroupsService.method.removeGroupImage);
  const texts = kinds[kind];

  async function remove() {
    const saved = await removeImage.mutateAsync({ groupId: group.id, kind: texts.imageKind });
    if (saved.groupVersion !== undefined) {
      onSaved(saved.groupVersion);
    }
    const shown = { version: saved.version, hasOwn: false };
    const { saved: made, loaded } = showSavedImage(
      queryClient,
      group.id,
      kind,
      shown,
      saved.groupVersion,
    );
    onShown(shown, made);
    await loaded;
  }

  return (
    <ConfirmAction
      title={texts.removeQuestion}
      description={`The group gets the default ${kind} instead.`}
      action="Remove"
      onConfirm={remove}
    >
      <Button variant="secondary">{texts.remove}</Button>
    </ConfirmAction>
  );
}
