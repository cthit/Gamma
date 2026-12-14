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
  type ApiKeyAccountScaffoldSettings,
  type ApiKeyInfoSettings,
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
    | { infoSettings: ApiKeyInfoSettings; accountScaffoldSettings?: never }
    | { accountScaffoldSettings: ApiKeyAccountScaffoldSettings; infoSettings?: never },
): { saved: Saved; loaded: Promise<void> } {
  const saved = change.infoSettings ?? change.accountScaffoldSettings;
  return showSaved<GetApiKeyResponse>(
    queryClient,
    createQueryOptions(ApiKeysService.method.getApiKey, { id: apiKeyId }, { transport }).queryKey,
    {
      kind: "state",
      version: (data) =>
        (change.infoSettings ? data.infoSettings : data.accountScaffoldSettings)?.version,
      saved: saved.version,
      patch: (data) => ({ ...data, ...change }),
    },
  );
}

interface Edit {
  version: number;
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

export function InfoSettingsCard({
  apiKeyId,
  settings,
  types,
}: {
  apiKeyId: string;
  settings: ApiKeyInfoSettings;
  types: string[];
}) {
  const queryClient = useQueryClient();
  const save = useMutation(ApiKeysService.method.setApiKeyInfoSettings);
  const { shown, edit, setEdit, saved } = useShownSettings(settings);
  const version = edit?.version ?? shown.version;
  const rows = edit?.rows ?? initialRows(shown.superGroupTypes);

  async function submit() {
    const answer = present(
      (
        await save.mutateAsync({
          id: apiKeyId,
          version,
          superGroupTypes: rows.map((row) => row.type),
        })
      ).settings,
    );
    const shown = showSavedSettings(queryClient, apiKeyId, { infoSettings: answer });
    saved(answer, shown.saved);
    toast.success("Info settings saved");
    await shown.loaded;
  }

  return (
    <SettingsCard
      title="Info settings"
      description="Choose which group types this key can read in the directory and on user profiles."
      rows={rows}
      setRows={(changed) => {
        setEdit({ version, rows: changed });
      }}
      types={types}
      onSave={submit}
    />
  );
}

export function AccountScaffoldSettingsCard({
  apiKeyId,
  settings,
  types,
}: {
  apiKeyId: string;
  settings: ApiKeyAccountScaffoldSettings;
  types: string[];
}) {
  const queryClient = useQueryClient();
  const save = useMutation(ApiKeysService.method.setApiKeyAccountScaffoldSettings);
  const { shown, edit, setEdit, saved } = useShownSettings(settings);
  const version = edit?.version ?? shown.version;
  const rows = edit?.rows ?? scaffoldRows(shown);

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
    const shown = showSavedSettings(queryClient, apiKeyId, { accountScaffoldSettings: answer });
    saved(answer, shown.saved);
    toast.success("Account scaffold settings saved");
    await shown.loaded;
  }

  return (
    <SettingsCard
      title="Account scaffold"
      description="Choose which group types to sync and which require managed accounts."
      rows={rows}
      setRows={(changed) => {
        setEdit({ version, rows: changed });
      }}
      types={types}
      onSave={submit}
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
  );
}

function scaffoldRows(settings: ApiKeyAccountScaffoldSettings): Row[] {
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

function SettingsCard({
  title,
  description,
  rows,
  setRows,
  types,
  onSave,
  extra,
}: {
  title: string;
  description: string;
  rows: Row[];
  setRows: (rows: Row[]) => void;
  types: string[];
  onSave: () => Promise<void>;
  extra?: (row: Row, update: (change: Partial<Row>) => void) => ReactNode;
}) {
  const nextKey = rows.reduce((max, row) => Math.max(max, row.key + 1), 0);
  const known = new Set(types);

  function update(key: number, change: Partial<Row>) {
    setRows(rows.map((row) => (row.key === key ? { ...row, ...change } : row)));
  }

  return (
    <RpcForm onSave={onSave}>
      <Card>
        <CardHeader>
          <CardTitle>{title}</CardTitle>
        </CardHeader>
        <CardContent className="gap-3">
          <p className="text-muted-foreground">{description}</p>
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
        </CardContent>
        <CardFooter>
          <Button
            variant="secondary"
            disabled={types.length === 0}
            onClick={() => {
              setRows([
                ...rows,
                { key: nextKey, type: types[0] ?? "", requiresManaged: false, saved: false },
              ]);
            }}
          >
            <Plus aria-hidden />
            Add type
          </Button>
          <Button type="submit">Save</Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}
