import { useMutation } from "@connectrpc/connect-query";
import { useQueryClient, useSuspenseQuery } from "@tanstack/react-query";
import {
  createFileRoute,
  type ErrorComponentProps,
  Link,
  useNavigate,
} from "@tanstack/react-router";
import { ConfirmAction } from "@/components/groups/confirm";
import { NotFoundOr } from "@/components/groups/not-found";
import {
  invalidateGroups,
  requireAdmin,
  superGroupTypeQuery,
  superGroupTypesQuery,
} from "@/components/groups/queries";
import { Button } from "@/components/ui/button";
import {
  clickableRowClass,
  DataTable,
  DataTableColumns,
  DataTableEmpty,
  rowLinkClass,
} from "@/components/data-table";
import { Page } from "@/components/page";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import { SuperGroupTypesService } from "@/gen/gamma/web/v1/groups_pb";
import type { ActionContext } from "@/lib/busy";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/types/$type")({
  loader: async ({ context: { queryClient }, params, ...load }) => {
    await requireAdmin(queryClient, load);
    await ensureQuery(queryClient, load, SuperGroupTypesService.method.getSuperGroupType, {
      type: params.type,
    });
  },
  component: TypePage,
  errorComponent: TypeNotFound,
});

/** The super groups of a type. A type without any can be deleted. */
function TypePage() {
  const { type } = Route.useParams();
  const { data } = useSuspenseQuery(superGroupTypeQuery(type));
  const queryClient = useQueryClient();
  const navigate = useNavigate();
  const remove = useMutation(SuperGroupTypesService.method.deleteSuperGroupType);

  async function deleteType({ leadTo }: ActionContext) {
    await remove.mutateAsync({ type });
    await invalidateGroups(queryClient, "none");
    // The page navigated to opens complete. An error is left for it to load again and show.
    await queryClient.query(superGroupTypesQuery()).catch(() => undefined);
    await leadTo(() => navigate({ to: "/types" }));
  }

  return (
    <Page
      width="narrow"
      back={{ to: "/types", label: "Types" }}
      title={data.type}
      titleId="type-title"
      description={`These are the super group that has ${data.type} as the type.`}
      actions={
        data.superGroups.length === 0 ? (
          <ConfirmAction
            title="Delete the super group type?"
            description="Are you sure you want to delete this super group type?"
            action="Delete"
            onConfirm={deleteType}
          >
            <Button variant="destructive">Delete</Button>
          </ConfirmAction>
        ) : null
      }
    >
      <DataTable aria-labelledby="type-title">
        <DataTableColumns columns={["Pretty name"]} />
        <TableBody>
          {data.superGroups.length === 0 ? (
            <DataTableEmpty colSpan={1}>{data.type} has no super groups</DataTableEmpty>
          ) : null}
          {data.superGroups.map((superGroup) => (
            <TableRow key={superGroup.id} className={clickableRowClass}>
              <TableCell>
                <Link
                  to="/super-groups/$id"
                  params={{ id: superGroup.id }}
                  className={rowLinkClass}
                >
                  {superGroup.prettyName}
                </Link>
              </TableCell>
            </TableRow>
          ))}
        </TableBody>
      </DataTable>
    </Page>
  );
}

function TypeNotFound({ error }: ErrorComponentProps) {
  const { type } = Route.useParams();
  return (
    <NotFoundOr error={error} back={{ to: "/types", label: "Go to all super group types" }}>
      Super group type: [{type}] was not found.
    </NotFoundOr>
  );
}
