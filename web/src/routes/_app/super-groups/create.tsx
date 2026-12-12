import { superGroupFields } from "@/components/groups/alumni";
import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import { createFileRoute, useNavigate } from "@tanstack/react-router";
import { useState } from "react";
import { invalidateGroups, requireAdmin, superGroupTypesQuery } from "@/components/groups/queries";
import {
  SuperGroupFormFields,
  type SuperGroupFormState,
} from "@/components/groups/super-group-form";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter } from "@/components/ui/card";
import { Page } from "@/components/page";
import { SuperGroupsService, SuperGroupTypesService } from "@/gen/gamma/web/v1/groups_pb";
import { fieldFailuresShownInPlace } from "@/lib/failures";
import { ensureQuery } from "@/lib/query";
import { fieldErrors } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import type { ActionContext } from "@/lib/busy";

export const Route = createFileRoute("/_app/super-groups/create")({
  loader: async ({ context: { queryClient }, ...load }) => {
    await requireAdmin(queryClient, load);
    await ensureQuery(queryClient, load, SuperGroupTypesService.method.listSuperGroupTypes, {});
  },
  component: CreateSuperGroupPage,
});

function CreateSuperGroupPage() {
  const navigate = useNavigate();
  const queryClient = useQueryClient();
  const { data } = useSuspenseQuery(superGroupTypesQuery());
  const create = useMutation(SuperGroupsService.method.createSuperGroup, {
    meta: fieldFailuresShownInPlace,
  });
  const [state, setState] = useState<SuperGroupFormState>(() => ({
    alumniOf: "",
    name: "",
    prettyName: "",
    svDescription: "",
    enDescription: "",
    type: data.types[0] ?? "",
  }));
  const errors = fieldErrors<keyof SuperGroupFormState>(create.error);

  async function submit(_form: HTMLFormElement, { leadTo }: ActionContext) {
    const { id } = await create.mutateAsync({ superGroup: superGroupFields(state) });
    await invalidateGroups(queryClient, "none");
    // Not once the admin has started to go elsewhere meanwhile.
    await leadTo(() => navigate({ to: "/super-groups/$id", params: { id } }));
  }

  return (
    <Page width="narrow" back={{ to: "/groups", label: "Groups" }} title="Create super group">
      <RpcForm onSave={submit}>
        <Card>
          <CardContent>
            <div className="flex flex-col gap-5">
              <SuperGroupFormFields
                state={state}
                onChange={(change) => {
                  setState((current) => ({ ...current, ...change }));
                }}
                types={data.types}
                errors={errors}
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
