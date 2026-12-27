import { createQueryOptions, useMutation } from "@connectrpc/connect-query";
import { useQueryClient, type QueryClient } from "@tanstack/react-query";
import { Plus } from "lucide-react";
import { useState, type ReactNode } from "react";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { present } from "@/components/groups/queries";
import {
  ApiKeysService,
  type ApiKeyDirectorySettings,
  type ApiKeyProvisionSettings,
  type GetApiKeyResponse,
} from "@/gen/gamma/web/v1/clients_pb";
import { showSaved, useSavedChanges, type Saved } from "@/lib/query";
import { transport } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { toast } from "@/lib/toast";

interface Row {
  key: number;
  type: string;
  requiresManaged: boolean;
  saved: boolean;
}

function showSavedSettings(
  queryClient: QueryClient,
  apiKeyId: string,
  change:
    | { directorySettings: ApiKeyDirectorySettings; provisionSettings?: never }
    | { provisionSettings: ApiKeyProvisionSettings; directorySettings?: never },
): { saved: Saved; loaded: Promise<void> } {
  const saved = change.directorySettings ?? change.provisionSettings;
  return showSaved<GetApiKeyResponse>(
    queryClient,
    createQueryOptions(ApiKeysService.method.getApiKey, { id: apiKeyId }, { transport }).queryKey,
    {
      kind: "state",
      version: (data) =>
        (change.directorySettings ? data.directorySettings : data.provisionSettings)?.version,
      saved: saved.version,
      patch: (data) => ({ ...data, ...change }),
    },
  );
}

interface Edit {
  version: number;
  restrictSuperGroupTypes: boolean;
  rows: Row[];
}

function useShownSettings<S extends { version: number }>(settings: S) {
  const [edit, setEdit] = useState<Edit>();
  const lastSaves = useSavedChanges<S>({ version: settings.version, dataUpdatedAt: 0 });
  return {
    shown: lastSaves.shown ?? settings,
    edit,
    setEdit,
    saved: (saved: S, made: Saved) => {
      lastSaves.record(saved, made);
      setEdit(undefined);
    },
  };
}

export function DirectorySettingsCard({
  apiKeyId,
  settings,
  types,
}: {
  apiKeyId: string;
  settings: ApiKeyDirectorySettings;
  types: string[];
}) {
  const queryClient = useQueryClient();
  const save = useMutation(ApiKeysService.method.setApiKeyDirectorySettings);
  const { shown, edit, setEdit, saved } = useShownSettings(settings);
  const version = edit?.version ?? shown.version;
  const restrict = edit?.restrictSuperGroupTypes ?? shown.restrictSuperGroupTypes;
  const rows = edit?.rows ?? initialRows(shown.superGroupTypes);

  async function submit() {
    const answer = present(
      (
        await save.mutateAsync({
          id: apiKeyId,
          version,
          restrictSuperGroupTypes: restrict,
          superGroupTypes: restrict ? rows.map((row) => row.type) : [],
        })
      ).settings,
    );
    const shownResult = showSavedSettings(queryClient, apiKeyId, { directorySettings: answer });
    saved(answer, shownResult.saved);
    toast.success("Directory settings saved");
    await shownResult.loaded;
  }

  return (
    <RpcForm onSave={submit}>
      <Card>
        <CardHeader>
          <CardTitle>Directory super-group types</CardTitle>
        </CardHeader>
        <CardContent className="gap-3">
          <p className="text-muted-foreground">
            Control which super-group types this key can read across directory endpoints.
          </p>
          <div className="flex flex-col gap-2">
            <label className="flex cursor-pointer items-center gap-3 text-sm">
              <input
                type="radio"
                className="size-4 accent-primary"
                name={`restrict-${apiKeyId}`}
                checked={!restrict}
                onChange={() => {
                  setEdit({ version, restrictSuperGroupTypes: false, rows });
                }}
              />
              All super-group types
            </label>
            <label className="flex cursor-pointer items-center gap-3 text-sm">
              <input
                type="radio"
                className="size-4 accent-primary"
                name={`restrict-${apiKeyId}`}
                checked={restrict}
                onChange={() => {
                  setEdit({ version, restrictSuperGroupTypes: true, rows });
                }}
              />
              Only selected super-group types
            </label>
          </div>
          {restrict ? (
            <TypeRowsEditor
              rows={rows}
              setRows={(changed) => {
                setEdit({ version, restrictSuperGroupTypes: true, rows: changed });
              }}
              types={types}
            />
          ) : null}
        </CardContent>
        <CardFooter>
          {restrict ? (
            <AddTypeButton
              rows={rows}
              types={types}
              onAdd={(next) => {
                setEdit({ version, restrictSuperGroupTypes: true, rows: next });
              }}
            />
          ) : null}
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

export function ProvisionSettingsCard({
  apiKeyId,
  settings,
  types,
}: {
  apiKeyId: string;
  settings: ApiKeyProvisionSettings;
  types: string[];
}) {
  const queryClient = useQueryClient();
  const save = useMutation(ApiKeysService.method.setApiKeyProvisionSettings);
  const { shown, edit, setEdit, saved } = useShownSettings(settings);
  const version = edit?.version ?? shown.version;
  const rows = edit?.rows ?? provisionRows(shown);

  async function submit() {
    const answer = present(
      (
        await save.mutateAsync({
          id: apiKeyId,
          version,
          superGroupTypes: rows.map(({ type, requiresManaged }) => ({ type, requiresManaged })),
        })
      ).settings,
    );
    const shownResult = showSavedSettings(queryClient, apiKeyId, { provisionSettings: answer });
    saved(answer, shownResult.saved);
    toast.success("Provisioning settings saved");
    await shownResult.loaded;
  }

  return (
    <RpcForm onSave={submit}>
      <Card>
        <CardHeader>
          <CardTitle>Account provisioning</CardTitle>
        </CardHeader>
        <CardContent className="gap-3">
          <p className="text-muted-foreground">
            Choose which super-group types to sync and which require managed accounts.
          </p>
          <TypeRowsEditor
            rows={rows}
            setRows={(changed) => {
              setEdit({ version, restrictSuperGroupTypes: true, rows: changed });
            }}
            types={types}
            extra={(row, update) => (
              <label className="flex cursor-pointer items-center gap-3 text-sm font-medium">
                <input
                  type="checkbox"
                  className="size-4 accent-primary disabled:cursor-wait"
                  checked={row.requiresManaged}
                  onChange={(event) => {
                    update({ requiresManaged: event.currentTarget.checked });
                  }}
                />
                Requires managed account for access
              </label>
            )}
          />
        </CardContent>
        <CardFooter>
          <AddTypeButton
            rows={rows}
            types={types}
            onAdd={(next) => {
              setEdit({ version, restrictSuperGroupTypes: true, rows: next });
            }}
          />
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}

function provisionRows(settings: ApiKeyProvisionSettings): Row[] {
  return settings.superGroupTypes.map((type, key) => ({
    key,
    type: type.type,
    requiresManaged: type.requiresManaged,
    saved: true,
  }));
}

function initialRows(types: string[]): Row[] {
  return types.map((type, key) => ({ key, type, requiresManaged: false, saved: true }));
}

function AddTypeButton({
  rows,
  types,
  onAdd,
}: {
  rows: Row[];
  types: string[];
  onAdd: (next: Row[]) => void;
}) {
  const nextKey = rows.reduce((max, row) => Math.max(max, row.key + 1), 0);
  return (
    <Button
      variant="secondary"
      disabled={types.length === 0}
      onClick={() => {
        onAdd([
          ...rows,
          { key: nextKey, type: types[0] ?? "", requiresManaged: false, saved: false },
        ]);
      }}
    >
      <Plus aria-hidden />
      Add type
    </Button>
  );
}

function TypeRowsEditor({
  rows,
  setRows,
  types,
  extra,
}: {
  rows: Row[];
  setRows: (rows: Row[]) => void;
  types: string[];
  extra?: (row: Row, update: (change: Partial<Row>) => void) => ReactNode;
}) {
  const known = new Set(types);

  function update(key: number, change: Partial<Row>) {
    setRows(rows.map((row) => (row.key === key ? { ...row, ...change } : row)));
  }

  if (rows.length === 0) {
    return <p className="text-sm text-muted-foreground">No super-group types selected.</p>;
  }

  return (
    <div className="flex flex-col gap-2">
      {rows.map((row) => (
        <div
          key={row.key}
          className="flex flex-wrap items-center gap-3 rounded-md border bg-muted/60 p-3"
        >
          <div className="flex min-w-0 flex-1 basis-64 flex-wrap items-center gap-x-4 gap-y-3">
            <div className="min-w-48 flex-1">
              <NativeSelect
                aria-label="Super group type"
                value={row.type}
                onChange={(event) => {
                  update(row.key, { type: event.currentTarget.value });
                }}
              >
                {known.has(row.type) ? null : (
                  <NativeSelectOption value={row.type}>{row.type}</NativeSelectOption>
                )}
                {types.map((type) => (
                  <NativeSelectOption key={type} value={type}>
                    {type}
                  </NativeSelectOption>
                ))}
              </NativeSelect>
            </div>
            {extra?.(row, (change) => {
              update(row.key, change);
            })}
          </div>
          <Button
            variant="secondary"
            size="sm"
            aria-label={row.saved ? `Remove ${row.type}` : "Remove new type"}
            onClick={() => {
              setRows(rows.filter((other) => other.key !== row.key));
            }}
          >
            Remove
          </Button>
        </div>
      ))}
    </div>
  );
}
