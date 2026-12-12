import { GroupName } from "@/components/groups/group-name";
import { useDirectoryList } from "@/components/use-directory-list";
import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { Link, linkOptions } from "@tanstack/react-router";
import { useState } from "react";
import { Pencil, Users } from "lucide-react";
import { EmptyState } from "@/components/empty-state";
import { SettingsSection } from "@/components/section";
import { Button } from "@/components/ui/button";
import { showSavedPostNames } from "@/components/groups/post-names";
import { meQuery } from "@/components/me/queries";
import { GroupsService } from "@/gen/gamma/web/v1/groups_pb";
import type { GetMeResponse, MyMembership } from "@/gen/gamma/web/v1/me_pb";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { FieldError } from "@/lib/forms";
import { GroupCover } from "@/components/directory-images";
import { useSavedChanges } from "@/lib/query";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { useMe } from "@/lib/session";
import { toast } from "@/lib/toast";
import { cn } from "@/lib/utils";

/** Every group you have been in, newest first, with your own name for each post. */
export function Memberships({ me }: { me: GetMeResponse }) {
  const list = useDirectoryList(me.memberships.length, "posts");
  return (
    <SettingsSection
      aside={list.toggle}
      title="Your groups"
      titleId="me-groups"
      description={
        <p>
          {me.memberships.length
            ? "Your memberships, newest first. Select a post nickname to edit it."
            : "Current and past memberships."}
        </p>
      }
    >
      {me.memberships.length === 0 ? (
        <EmptyState icon={Users} titleAs="p" className="py-5">
          <p>You&apos;re not in a group yet.</p>
        </EmptyState>
      ) : (
        <ol id={list.id} aria-labelledby="me-groups" className="divide-y">
          {me.memberships.map((membership, index) => (
            <Membership
              key={`${membership.groupId}/${membership.postId}`}
              membership={membership}
              hidden={index >= list.visible}
            />
          ))}
        </ol>
      )}
    </SettingsSection>
  );
}

function Membership({ membership, hidden }: { membership: MyMembership; hidden: boolean }) {
  const group = linkOptions({
    to: "/super-groups/$id",
    params: { id: membership.superGroupId },
    hash: `g-${membership.groupId}`,
  });
  return (
    <li hidden={hidden} className="flex min-w-0 items-center gap-3 px-3 py-2 sm:px-4">
      <Link {...group} tabIndex={-1} aria-hidden className="flex-none">
        <GroupCover
          id={membership.groupId}
          version={membership.bannerVersion}
          lazy
          className={cn(
            "aspect-[3/2] w-14 sm:w-16 rounded-md border",
            membership.alumni && "grayscale-[0.85] sepia-[0.3] contrast-[0.95]",
          )}
        />
      </Link>
      <div className="grid min-w-0 flex-1 grid-cols-[minmax(0,1fr)]">
        <Link
          {...group}
          className="min-h-6 max-w-full justify-self-start font-semibold wrap-break-word hover:text-primary-text hover:underline"
        >
          <GroupName name={membership.groupName} />
        </Link>
        <OwnPostName membership={membership} />
      </div>
    </li>
  );
}

/**
 * Your own name for a post reads as text until you point at it or edit it. Save sits inside the
 * field while you edit, and is hidden otherwise.
 */
function OwnPostName({ membership }: { membership: MyMembership }) {
  const queryClient = useQueryClient();
  const userId = useMe().id;
  const { dataUpdatedAt } = useSuspenseQuery(meQuery());
  // What the member typed, and the saved name they started from: the name they saw. Loading home
  // again, such as when the window gets the focus back, changes neither, so a save never sends a
  // name they didn't see as the one they changed. Without a draft the field shows the saved name.
  const [draft, setDraft] = useState<{ name: string; from: string }>();
  // The name the last save made, shown until home shows it or something newer: home may not have
  // taken the answer, such as when it holds the group from before another change.
  const lastSaves = useSavedChanges<string>({
    version: membership.groupVersion,
    dataUpdatedAt,
  });
  const savedName = lastSaves.shown ?? membership.ownPostName;
  const label = `Your own name for ${membership.postName} in ${membership.groupName}`;
  const errorId = `own-post-name-${membership.groupId}-${membership.postId}-error`;

  // The same call as the group's page makes, for this one post.
  const save = useMutation(GroupsService.method.updateMyPostNames, {
    meta: fieldFailuresShownInPlace,
  });
  const error = fieldErrors<"posts[0].unofficialPostName">(save.error)[
    "posts[0].unofficialPostName"
  ];

  /** Saves the name, and shows it here and on the group's page. */
  async function submit() {
    const sent = draft?.name ?? savedName;
    const from = draft?.from ?? savedName;
    const { unofficialPostNames, groupVersion } = await save.mutateAsync({
      groupId: membership.groupId,
      // Gamma saves nothing when someone else changed it since.
      posts: [
        { postId: membership.postId, unofficialPostName: sent, loadedUnofficialPostName: from },
      ],
    });
    // As saved, trimmed, which the next save changes from.
    const ownPostName = unofficialPostNames[0] ?? "";
    // Shown at once, here and on the group's page, when they show the group the save changed.
    const { saved, loaded } = showSavedPostNames(queryClient, {
      groupId: membership.groupId,
      userId,
      names: new Map([[membership.postId, ownPostName]]),
      groupVersion,
    });
    // The field shows the name just saved, and the next save changes from it, until home shows it
    // or something newer, also when home doesn't load again.
    lastSaves.record(ownPostName, saved);
    setDraft(undefined);
    toast.success(`Saved your own name for ${membership.postName}`);
    await loaded;
  }

  return (
    <RpcForm className="group flex flex-wrap items-center gap-x-3 gap-y-1" onSave={submit}>
      <Link
        to="/posts/$id"
        params={{ id: membership.postId }}
        className="inline-flex min-h-6 items-center text-sm font-medium text-primary-text hover:underline"
      >
        {membership.postName}
      </Link>
      <span className="relative -ml-2 flex max-w-72 min-w-0 flex-[1_1_8rem]">
        <Pencil
          aria-hidden
          className="pointer-events-none absolute top-1/2 right-2 size-3.5 -translate-y-1/2 text-muted-foreground group-focus-within:hidden"
        />
        <input
          name="ownPostName"
          value={draft?.name ?? savedName}
          onChange={(event) => {
            const name = event.currentTarget.value;
            // The saved name when the member started typing.
            setDraft((current) => ({ name, from: current?.from ?? savedName }));
          }}
          aria-label={label}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? errorId : undefined}
          placeholder="Your own name for it"
          maxLength={50}
          autoComplete="off"
          spellCheck={false}
          className="h-10 w-full min-w-0 rounded-md sm:h-8 border border-transparent bg-transparent pl-2 pr-8 text-sm text-muted-foreground transition-colors placeholder:text-muted-foreground hover:border-border hover:bg-card focus:border-ring focus:bg-card focus:pr-16 focus:text-foreground focus:ring-[3px] focus:ring-ring/30 focus:outline-none aria-invalid:border-destructive"
        />
        <Button
          type="submit"
          size="xs"
          className="absolute top-1/2 right-1 hidden h-8 -translate-y-1/2 group-focus-within:inline-flex after:absolute after:-inset-1 sm:h-6"
        >
          Save
        </Button>
      </span>
      {error ? (
        <span className="basis-full">
          <FieldError id={errorId}>{error}</FieldError>
        </span>
      ) : null}
    </RpcForm>
  );
}
