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
import { ensureQuery, fetchFreshQuery } from "@/lib/query";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import type { ActionContext } from "@/lib/busy";
import { refreshDirectory } from "@/lib/refresh-directory";

export const Route = createFileRoute("/_app/groups/create")({
  validateSearch: (search: Record<string, unknown>): { superGroup?: string } =>
    typeof search["superGroup"] === "string" && search["superGroup"]
      ? { superGroup: search["superGroup"] }
      : {},
  loaderDeps: ({ search }) => ({ superGroup: search.superGroup }),
  remountDeps: ({ loaderDeps }) => loaderDeps,
  loader: {
    handler: async ({ context: { queryClient }, deps, ...load }) => {
      await requireAdmin(queryClient, load);
      prefetchPeople(queryClient, load);
      let options = await ensureQuery(
        queryClient,
        load,
        GroupsService.method.getGroupFormOptions,
        {},
      );
      if (
        options.superGroups.length === 0 ||
        (deps.superGroup && !options.superGroups.some((option) => option.id === deps.superGroup))
      ) {
        options = await fetchFreshQuery(
          queryClient,
          load,
          GroupsService.method.getGroupFormOptions,
          {},
        );
      }
      const superGroupId = options.superGroups.some((option) => option.id === deps.superGroup)
        ? deps.superGroup
        : options.superGroups[0]?.id;
      const suggestion = superGroupId
        ? await fetchFreshQuery(queryClient, load, GroupsService.method.suggestNextGroup, {
            superGroupId,
          })
        : undefined;
      return { superGroupId: superGroupId ?? "", suggestion };
    },
    staleReloadMode: "blocking",
  },
  preload: false,
  gcTime: 0,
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
  const loadedAt = Route.useMatch({ select: (match) => match.updatedAt });
  return <CreateGroupForm key={loadedAt} />;
}

function CreateGroupForm() {
  const loaded = Route.useLoaderData();
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { data: options } = useSuspenseQuery(groupFormOptionsQuery());
  const create = useMutation(GroupsService.method.createGroup, {
    meta: fieldFailuresShownInPlace,
  });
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
  const [sentRows, setSentRows] = useState<readonly string[]>([]);

  async function suggest(superGroupId: string) {
    let next: Suggested;
    try {
      next = suggested(await queryClient.query(nextGroupQuery(superGroupId)));
    } catch {
      return;
    }
    setForm((current) => {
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
    await refreshDirectory(queryClient, "none");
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
