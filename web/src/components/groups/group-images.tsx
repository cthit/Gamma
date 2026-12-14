import { Code } from "@connectrpc/connect";
import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery, type QueryClient } from "@tanstack/react-query";
import { useId, useState } from "react";
import { ConfirmButton } from "@/components/confirm-button";
import { groupQuery } from "@/components/groups/queries";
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
import { refreshDirectory } from "@/lib/refresh-directory";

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
  },
} as const;

type ImageKind = keyof typeof kinds;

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
  return { saved, loaded: refreshDirectory(queryClient) };
}

interface SavedImage {
  version: string;
  hasOwn: boolean;
}

function useShownImage(group: Group, kind: ImageKind) {
  const { dataUpdatedAt } = useSuspenseQuery(groupQuery(group.id));
  const { shown, record } = useSavedChanges<SavedImage>({ version: group.version, dataUpdatedAt });
  const image: SavedImage = shown ?? {
    version: kinds[kind].version(group),
    hasOwn: kinds[kind].hasOwn(group),
  };
  return { image, record };
}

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
  const [tooLarge, setTooLarge] = useState(false);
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
    const limit = input.dataset["maxSize"];
    if (limit !== undefined && chosen.size > Number(limit)) {
      setTooLarge(true);
      return;
    }
    setFile(chosen);
  }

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

  return (
    <RpcForm onSave={upload}>
      <Card>
        <CardHeader>
          <CardTitle>{texts.title}</CardTitle>
        </CardHeader>
        <CardContent className="items-center">
          <img
            src={
              kind === "avatar"
                ? groupAvatarUrl(group.id, image.version, session.defaultGroupAvatarVersion)
                : groupBannerUrl(group.id, image.version)
            }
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

function RemoveImageButton({
  group,
  kind,
  onSaved,
  onShown,
}: {
  group: Group;
  kind: ImageKind;
  onSaved: (groupVersion: number) => void;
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
    <ConfirmButton
      title={texts.removeQuestion}
      description={`The group gets the default ${kind} instead.`}
      confirm="Remove"
      action={remove}
      triggerVariant="secondary"
    >
      {texts.remove}
    </ConfirmButton>
  );
}
