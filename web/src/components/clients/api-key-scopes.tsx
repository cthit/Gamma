import { createQueryOptions, useMutation } from "@connectrpc/connect-query";
import { useQueryClient } from "@tanstack/react-query";
import { ShieldAlert } from "lucide-react";
import { useState } from "react";
import { Badge } from "@/components/ui/badge";
import { Button } from "@/components/ui/button";
import { Card, CardContent, CardFooter, CardHeader, CardTitle } from "@/components/ui/card";
import {
  ApiKeysService,
  type ApiKeyDetails,
  type ApiKeyScopeOption,
  type GetApiKeyResponse,
} from "@/gen/gamma/web/v1/clients_pb";
import { showSaved, useSavedChanges } from "@/lib/query";
import { transport } from "@/lib/rpc";
import { RpcForm } from "@/lib/rpc-form";
import { toast } from "@/lib/toast";
import { forgetApiKeyList } from "./queries";

const SENSITIVE_SCOPES = new Set([
  "directory:read",
  "memberships:read",
  "allowlist:write",
  "accounts:provision",
]);

export function ScopeBadges({
  scopes,
  scopeOptions,
}: {
  scopes: string[];
  scopeOptions?: ApiKeyScopeOption[];
}) {
  const sensitiveSet = scopeOptions
    ? new Set(scopeOptions.filter((option) => option.sensitive).map((option) => option.name))
    : SENSITIVE_SCOPES;

  if (scopes.length === 0) {
    return <span className="text-sm text-muted-foreground">None</span>;
  }

  return (
    <div className="flex flex-wrap gap-1.5">
      {scopes.map((scope) => {
        const sensitive = sensitiveSet.has(scope);
        return (
          <Badge
            key={scope}
            variant={sensitive ? "warning" : "secondary"}
            className="font-mono text-[0.75rem]"
          >
            {sensitive ? <ShieldAlert aria-hidden /> : null}
            {scope}
          </Badge>
        );
      })}
    </div>
  );
}

export function ScopePicker({
  options,
  selected,
  onChange,
  disabled = false,
  lockedScopes,
}: {
  options: ApiKeyScopeOption[];
  selected: string[];
  onChange: (next: string[]) => void;
  disabled?: boolean;
  lockedScopes?: Set<string> | undefined;
}) {
  const selectedSet = new Set(selected);

  function toggle(name: string, checked: boolean) {
    if (lockedScopes?.has(name)) {
      return;
    }
    const next = new Set(selectedSet);
    if (checked) {
      next.add(name);
    } else {
      next.delete(name);
    }
    onChange(options.map((option) => option.name).filter((scope) => next.has(scope)));
  }

  return (
    <div className="flex flex-col gap-2">
      {options.map((option) => {
        const locked = lockedScopes?.has(option.name) ?? false;
        const checked = selectedSet.has(option.name);
        const inputId = `scope-${option.name.replace(":", "-")}`;
        return (
          <div
            key={option.name}
            className="flex items-start gap-3 rounded-md border bg-muted/40 p-3 has-[:disabled]:opacity-75"
          >
            <input
              id={inputId}
              type="checkbox"
              className="mt-0.5 size-4 shrink-0 cursor-pointer accent-primary disabled:cursor-not-allowed"
              checked={checked}
              disabled={disabled || locked}
              onChange={(event) => {
                toggle(option.name, event.currentTarget.checked);
              }}
            />
            <div className="flex min-w-0 flex-1 flex-col gap-1">
              <div className="flex flex-wrap items-center gap-2">
                <label htmlFor={inputId} className="cursor-pointer font-mono text-xs font-medium">
                  {option.name}
                </label>
                {option.sensitive ? (
                  <Badge variant="warning">
                    <ShieldAlert aria-hidden />
                    Sensitive
                  </Badge>
                ) : null}
                {locked ? <Badge variant="outline">Required</Badge> : null}
              </div>
              <p className="text-xs text-muted-foreground">{option.description}</p>
            </div>
          </div>
        );
      })}
    </div>
  );
}

interface ScopeEdit {
  version: number;
  scopes: string[];
}

export function ApiKeyScopesCard({
  apiKey,
  scopeOptions,
  editable,
}: {
  apiKey: ApiKeyDetails;
  scopeOptions: ApiKeyScopeOption[];
  editable: boolean;
}) {
  const queryClient = useQueryClient();
  const save = useMutation(ApiKeysService.method.setApiKeyScopes);
  const [edit, setEdit] = useState<ScopeEdit>();
  const lastSaves = useSavedChanges<{ version: number; scopes: string[] }>({
    version: apiKey.version,
    dataUpdatedAt: 0,
  });

  const shown = lastSaves.shown ?? { version: apiKey.version, scopes: apiKey.scopes };
  const version = edit?.version ?? shown.version;
  const selected = edit?.scopes ?? shown.scopes;
  const isClientKey = shown.scopes.includes("clients:self");
  const visibleOptions = isClientKey
    ? scopeOptions
    : scopeOptions.filter((option) => !option.clientOnly);
  const lockedScopes = isClientKey ? new Set(["clients:self"]) : undefined;

  async function submit() {
    const answer = await save.mutateAsync({
      id: apiKey.id,
      version,
      scopes: selected,
    });
    const next = { version: answer.version, scopes: answer.scopes };
    const shownResult = showSaved<GetApiKeyResponse>(
      queryClient,
      createQueryOptions(ApiKeysService.method.getApiKey, { id: apiKey.id }, { transport })
        .queryKey,
      {
        kind: "state",
        version: (data) => data.apiKey?.version,
        saved: answer.version,
        patch: (data) =>
          data.apiKey
            ? {
                ...data,
                apiKey: { ...data.apiKey, version: answer.version, scopes: answer.scopes },
              }
            : data,
      },
    );
    lastSaves.record(next, shownResult.saved);
    setEdit(undefined);
    forgetApiKeyList(queryClient);
    toast.success("Scopes saved");
    await shownResult.loaded;
  }

  if (!editable) {
    return (
      <Card>
        <CardHeader>
          <CardTitle>Scopes</CardTitle>
        </CardHeader>
        <CardContent className="gap-3">
          <p className="text-muted-foreground">
            {isClientKey
              ? "Scopes for user-owned client keys cannot be modified."
              : "You cannot modify this key's scopes."}
          </p>
          <ScopeBadges scopes={shown.scopes} scopeOptions={scopeOptions} />
        </CardContent>
      </Card>
    );
  }

  return (
    <RpcForm onSave={submit}>
      <Card>
        <CardHeader>
          <CardTitle>Scopes</CardTitle>
        </CardHeader>
        <CardContent className="gap-3">
          <p className="text-muted-foreground">
            Choose the exact permissions granted to this API key.
          </p>
          <ScopePicker
            options={visibleOptions}
            selected={selected}
            onChange={(next) => {
              setEdit({ version, scopes: next });
            }}
            lockedScopes={lockedScopes}
          />
          {selected.includes("memberships:read") &&
          !selected.includes("profiles:read") &&
          !selected.includes("directory:read") ? (
            <p className="text-xs text-muted-foreground">
              Note: group and super-group member endpoints also require{" "}
              <span className="font-mono">profiles:read</span> (or{" "}
              <span className="font-mono">directory:read</span>).
            </p>
          ) : null}
        </CardContent>
        <CardFooter>
          <Button type="submit" disabled={selected.length === 0}>
            Save scopes
          </Button>
        </CardFooter>
      </Card>
    </RpcForm>
  );
}
