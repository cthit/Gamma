import { type APIResponse } from "@playwright/test";

export interface ApiSnapshot {
  status: number;
  contentType: string | null;
  body: unknown;
}

export async function toApiSnapshot(
  response: APIResponse,
): Promise<ApiSnapshot> {
  const contentTypeRaw = response.headers()["content-type"] ?? null;
  const contentType = contentTypeRaw?.split(";")[0] ?? null;
  const bodyRaw = await response.text();

  let body: unknown = null;
  if (bodyRaw.length > 0) {
    if (contentType === "application/json" || contentType?.endsWith("+json")) {
      body = normalizeSnapshotValue(JSON.parse(bodyRaw) as unknown);
    } else {
      body = bodyRaw;
    }
  }

  return {
    status: response.status(),
    contentType,
    body,
  };
}

function normalizeSnapshotValue(value: unknown): unknown {
  if (Array.isArray(value)) {
    const normalizedItems = value.map(normalizeSnapshotValue);
    if (normalizedItems.every((item) => isPlainObject(item))) {
      return [...normalizedItems].sort((a, b) =>
        JSON.stringify(a).localeCompare(JSON.stringify(b)),
      );
    }
    return normalizedItems;
  }

  if (!isPlainObject(value)) {
    return value;
  }

  const entries = Object.entries(value).sort(([left], [right]) =>
    left.localeCompare(right),
  );
  const normalizedObject: Record<string, unknown> = {};
  for (const [key, entryValue] of entries) {
    if (key === "timestamp") {
      normalizedObject[key] = "<timestamp>";
      continue;
    }
    normalizedObject[key] = normalizeSnapshotValue(entryValue);
  }
  return normalizedObject;
}

function isPlainObject(value: unknown): value is Record<string, unknown> {
  return typeof value === "object" && value !== null && !Array.isArray(value);
}
