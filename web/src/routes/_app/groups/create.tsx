import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { GroupFormFields } from "@/components/groups/group-form";
import {
  toGroupFields,
  type GroupFieldErrors,
  type GroupFormState,
} from "@/components/groups/group-form-state";
import {
  groupFormOptionsQuery,
  invalidateGroups,
  nextGroupQuery,
  prefetchPeople,
  requireAdmin,
} from "@/components/groups/queries";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { Page } from "@/components/page";
import {
  GroupsService,
  YearKind,
  type SuggestNextGroupResponse,
} from "@/gen/gamma/web/v1/groups_pb";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { ensureQuery, loadQueryOptions } from "@/lib/query";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import type { ActionContext } from "@/lib/busy";

export const Route = createFileRoute("/_app/groups/create")({
  validateSearch: (search: Record<string, unknown>): { superGroup?: string } =>
    typeof search["superGroup"] === "string" && search["superGroup"]
      ? { superGroup: search["superGroup"] }
      : {},
  loaderDeps: ({ search }) => ({ superGroup: search.superGroup }),
  // The form starts anew for another super group, such as "New group in B" from the search while
  // the form is open for A: the page stays, and would keep A's fields.
  remountDeps: ({ loaderDeps }) => loaderDeps,
  loader: async ({ context: { queryClient }, deps, ...load }) => {
    await requireAdmin(queryClient, load);
    prefetchPeople(queryClient, load);
    const options = await ensureQuery(
      queryClient,
      load,
      GroupsService.method.getGroupFormOptions,
      {},
    );
    // The form starts as the next group of the super group it was opened for, or of the first.
    const superGroupId = options.superGroups.some((option) => option.id === deps.superGroup)
      ? deps.superGroup
      : options.superGroups[0]?.id;
    const suggestion = superGroupId
      ? await queryClient.query(
          loadQueryOptions(load, GroupsService.method.suggestNextGroup, { superGroupId }),
        )
      : undefined;
    return { superGroupId: superGroupId ?? "", suggestion };
  },
  component: CreateGroupPage,
});

type Suggested = Pick<GroupFormState, "name" | "prettyName" | "yearKind" | "yearStart">;

function suggested(suggestion: SuggestNextGroupResponse | undefined): Suggested {
  return {
    name: suggestion?.name ?? "",
    prettyName: suggestion?.prettyName ?? "",
    yearKind:
      suggestion && suggestion.yearKind !== YearKind.UNSPECIFIED
        ? suggestion.yearKind
        : YearKind.NONE,
    yearStart: suggestion?.yearStart?.toString() ?? "",
  };
}

function CreateGroupPage() {
  const loaded = Route.useLoaderData();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { data: options } = useSuspenseQuery(groupFormOptionsQuery());
  const create = useMutation(GroupsService.method.createGroup, {
    meta: fieldFailuresShownInPlace,
  });
  // The fields, and what was last suggested: fields the admin changed since are theirs.
  const [form, setForm] = useState<{ fields: GroupFormState; suggested: Suggested }>(() => ({
    fields: {
      ...suggested(loaded.suggestion),
      superGroupId: loaded.superGroupId,
      members: [],
    },
    suggested: suggested(loaded.suggestion),
  }));
  const state = form.fields;
  const errors: GroupFieldErrors = fieldErrors(create.error);
  // The rows of members that the last save sent, which its errors are about.
  const [sentRows, setSentRows] = useState<readonly string[]>([]);

  async function suggest(superGroupId: string) {
    let next: Suggested;
    try {
      next = suggested(await queryClient.query(nextGroupQuery(superGroupId)));
    } catch {
      return; // Keep what is there; the admin can type it.
    }
    setForm((current) => {
      // An answer for a super group that is no longer chosen is dropped.
      if (current.fields.superGroupId !== superGroupId) return current;
      const fields = current.fields;
      const before = current.suggested;
      const untouched = (field: "name" | "prettyName" | "yearStart") =>
        fields[field] === "" || fields[field] === before[field];
      const change: Partial<GroupFormState> = {};
      if (untouched("name")) change.name = next.name;
      if (untouched("prettyName")) change.prettyName = next.prettyName;
      if (fields.yearKind === before.yearKind && untouched("yearStart")) {
        change.yearKind = next.yearKind;
        change.yearStart = next.yearStart;
      }
      return { fields: { ...fields, ...change }, suggested: next };
    });
  }

  async function submit(_form: HTMLFormElement, { leadTo }: ActionContext) {
    setSentRows(state.members.map((member) => member.key));
    const { id } = await create.mutateAsync({ group: toGroupFields(state) });
    await invalidateGroups(queryClient, "none");
    // Not once the admin has started to go elsewhere meanwhile.
    await leadTo(() => navigate({ to: "/groups/$id", params: { id } }));
  }

  return (
    <Page width="narrow" back={{ to: "/groups", label: "Groups" }} title="Create group">
      <RpcForm onSave={submit}>
        <Card>
          <CardContent>
            <div className="flex flex-col gap-5">
              <GroupFormFields
                state={state}
                onChange={(change) => {
                  setForm((current) => ({ ...current, fields: { ...current.fields, ...change } }));
                }}
                options={options}
                errors={errors}
                sentRows={sentRows}
                superGroupFirst
                onSuperGroupChange={(superGroupId) => void suggest(superGroupId)}
              />
            </div>
          </CardContent>
          <CardFooter>
            <Button type="submit">Create</Button>
          </CardFooter>
        </Card>
      </RpcForm>
    </Page>
  );
}
