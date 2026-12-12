import { Undo2 } from "lucide-react";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { Badge } from "@/components/ui/badge";
import { useId, useState } from "react";
import { DataTable, DataTableColumns, DataTableEmpty } from "@/components/data-table";
import { Page } from "@/components/page";
import { SearchInput, Toolbar } from "@/components/toolbar";
import { Button } from "@/components/ui/button";
import { TableBody, TableCell, TableRow } from "@/components/ui/table";
import type { AdminPageUser } from "@/gen/gamma/web/v1/admin_pb";
import { RpcForm } from "@/lib/rpc-form";
import { matches } from "@/lib/search-index";

function checkedIds(users: AdminPageUser[]) {
  return new Set(users.filter((user) => user.checked).map((user) => user.id));
}

/**
 * Everyone in Gamma with a checkbox each, such as who is an admin, saved all at once. `save` saves
 * the checked users, with the users who were checked when the form was loaded so that Gamma can
 * turn the save away when someone else changed them meanwhile, and returns everyone as they are
 * now, or nothing when they could not be loaded again. It throws when saving failed.
 */
export function PeopleChecklist({
  title,
  column,
  users,
  save,
}: {
  title: string;
  /** The header of the column of checkboxes, and the start of each checkbox's label. */
  column: string;
  users: AdminPageUser[];
  save: (userIds: string[], loadedUserIds: string[]) => Promise<AdminPageUser[] | undefined>;
}) {
  const titleId = useId();
  const bodyId = useId();
  // Who was checked when the form was loaded or last saved. Refetches of `users` leave it, and the
  // boxes, as they are: saving them must not undo a change that the form never showed.
  const [loaded, setLoaded] = useState(() => checkedIds(users));
  const [checked, setChecked] = useState(() => checkedIds(users));
  const [query, setQuery] = useState("");

  const [filter, setFilter] = useState("all");
  const changed = (id: string) => loaded.has(id) !== checked.has(id);
  const changes = users.filter((user) => changed(user.id)).length;
  const shown = users.filter((user) => {
    if (filter === "checked" && !checked.has(user.id)) return false;
    if (filter === "changed" && !changed(user.id)) return false;
    return matches(query, [user.nick, user.firstName, user.lastName].join(" "), user.cid);
  });
  const shownIds = new Set(shown.map((user) => user.id));

  async function submit() {
    const saved = await save([...checked], [...loaded]);
    if (saved) {
      setLoaded(checkedIds(saved));
      setChecked(checkedIds(saved));
      if (filter === "changed") setFilter("all");
    }
  }

  function toggle(id: string, on: boolean) {
    setChecked((current) => {
      const next = new Set(current);
      if (on) {
        next.add(id);
      } else {
        next.delete(id);
      }
      return next;
    });
  }

  return (
    <RpcForm onSave={submit} className="w-full">
      <Page
        title={title}
        titleId={titleId}
        actions={
          <>
            <span role="status" className="text-meta text-muted-foreground tabular-nums">
              {changes === 0 ? (
                <>{checked.size} selected</>
              ) : (
                <>
                  {changes} unsaved {changes === 1 ? "change" : "changes"}
                </>
              )}
            </span>
            {changes ? (
              <Button
                variant="secondary"
                onClick={() => {
                  setChecked(new Set(loaded));
                  if (filter === "changed") setFilter("all");
                }}
              >
                <Undo2 aria-hidden />
                Undo changes
              </Button>
            ) : null}
            <Button type="submit">Save</Button>
          </>
        }
        toolbar={
          <Toolbar>
            <SearchInput
              aria-label="Find people by name, nick or cid"
              aria-controls={bodyId}
              placeholder="Name, nick or CID"
              value={query}
              onChange={(event) => {
                setQuery(event.target.value);
              }}
              onKeyDown={(event) => {
                // Enter in the filter would save the form.
                if (event.key === "Enter") {
                  event.preventDefault();
                }
              }}
            />
            <div className="min-w-0">
              <NativeSelect
                aria-label="Filter people"
                aria-controls={bodyId}
                value={filter}
                onChange={(event) => {
                  setFilter(event.currentTarget.value);
                }}
              >
                <NativeSelectOption value="all">Everyone ({users.length})</NativeSelectOption>
                <NativeSelectOption value="checked">Selected ({checked.size})</NativeSelectOption>
                <NativeSelectOption value="changed">Unsaved changes ({changes})</NativeSelectOption>
              </NativeSelect>
            </div>
          </Toolbar>
        }
      >
        <DataTable aria-labelledby={titleId}>
          <DataTableColumns
            columns={[
              { label: column, className: "w-0 max-sm:whitespace-normal" },
              { label: "First name", className: "hidden sm:table-cell" },
              "Nick",
              { label: "Last name", className: "hidden sm:table-cell" },
            ]}
          />
          <TableBody id={bodyId}>
            {users.map((user) => (
              <TableRow
                key={user.id}
                hidden={!shownIds.has(user.id)}
                data-state={changed(user.id) ? "selected" : undefined}
              >
                <TableCell className="py-0">
                  {/* The whole cell toggles the checkbox, a target as big as a finger. */}
                  <label className="-ml-3 grid size-10 cursor-pointer place-items-center">
                    <input
                      type="checkbox"
                      name={user.id}
                      aria-label={`${column}: ${user.firstName} ${user.nick} ${user.lastName}`}
                      checked={checked.has(user.id)}
                      onChange={(event) => {
                        toggle(user.id, event.target.checked);
                      }}
                      className="block size-4 cursor-pointer accent-primary disabled:cursor-wait"
                    />
                  </label>
                </TableCell>
                <TableCell className="hidden wrap-anywhere sm:table-cell">
                  {user.firstName}
                </TableCell>
                <TableCell className="wrap-anywhere">
                  <div className="flex flex-wrap items-center gap-x-2 gap-y-1">
                    <span className="font-semibold">{user.nick}</span>
                    <span className="font-mono text-xs text-muted-foreground">{user.cid}</span>
                    {changed(user.id) ? (
                      <Badge variant={checked.has(user.id) ? "default" : "warning"}>
                        {checked.has(user.id) ? "Added" : "Removed"}
                      </Badge>
                    ) : null}
                  </div>
                  <span className="text-meta text-muted-foreground sm:hidden">
                    {user.firstName} {user.lastName}
                  </span>
                </TableCell>
                <TableCell className="hidden wrap-anywhere sm:table-cell">
                  {user.lastName}
                </TableCell>
              </TableRow>
            ))}
            {shown.length === 0 ? <DataTableEmpty colSpan={4}>No one found.</DataTableEmpty> : null}
          </TableBody>
        </DataTable>
      </Page>
    </RpcForm>
  );
}
