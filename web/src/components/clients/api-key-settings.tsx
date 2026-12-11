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

/**
 * Shows the settings that a save answers with on the api key's page at once, unless the page holds
 * newer settings by then, such as someone else's change that it loaded meanwhile (see showSaved).
 * `loaded` settles once the page has loaded them again.
 */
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

/**
 * What the admin changed of an api key's settings, and the version of the settings they changed it
 * from: saving fails if someone else saved meanwhile, also when loading the page again has shown
 * their change around the card. Until the admin changes something the card shows the settings as
 * loaded, also newer ones, such as someone else's change loaded when the window gets the focus
 * back.
 */
interface Edit {
  version: number;
  rows: Row[];
}

/**
 * The settings a card shows: what the admin changed, or else what the card saved last, until the
 * page shows that or something newer (see showSaved), or else the settings the page loaded.
 */
function useShownSettings<S extends { version: number }>(settings: S) {
  const [edit, setEdit] = useState<Edit>();
  const lastSaves = useSavedChanges<S>({ version: settings.version, dataUpdatedAt: 0 });
  return {
    shown: lastSaves.shown ?? settings,
    edit,
    setEdit,
    /** Shows the settings that a save answered with. */
    saved: (saved: S, made: Saved) => {
      lastSaves.record(saved, made);
      setEdit(undefined);
    },
  };
}

/** Which super group types an info api key gives information about. */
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
    // The card stays disabled until the page has loaded what was saved.
    await shown.loaded;
  }

  return (
    <SettingsCard
      title="Info settings"
      description="Set the super group types from which the information will be query from."
      rows={rows}
      setRows={(changed) => {
        setEdit({ version, rows: changed });
      }}
      types={types}
      onSave={submit}
    />
  );
}

/** Which super group types the account scaffold api key covers, and whether they need managed accounts. */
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
  // As for the info settings.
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
      description="Set the super group types from which the information will query from"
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
  /** Saves the rows, and settles once that is done or has failed: the card is disabled till then. */
  onSave: () => Promise<void>;
  /** More controls of a row. */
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
                    {/* A type that no longer exists stays shown until it is removed. */}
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
