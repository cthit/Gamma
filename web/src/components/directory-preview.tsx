import { GroupName } from "@/components/groups/group-name";
import { Link } from "@tanstack/react-router";
import { ArrowUpRight } from "lucide-react";
import { useState } from "react";
import {
  Dialog,
  DialogClose,
  DialogContent,
  DialogDescription,
  DialogHeader,
  DialogTitle,
  DialogTrigger,
} from "@/components/ui/dialog";
import { SearchInput } from "@/components/toolbar";
import { matches } from "@/lib/search-index";
import { cn } from "@/lib/utils";

interface Entry {
  id: string;
  name: string;
}

interface Preview {
  kind: "groups" | "members";
  owner: string;
  entries: readonly Entry[];
  query: string;
  selected?: string | undefined;
}

function destination(kind: Preview["kind"]) {
  return kind === "groups" ? "/super-groups/$id" : "/users/$id";
}

export function DirectoryPreview({ kind, owner, entries, query, selected }: Preview) {
  if (!entries.length) return null;
  const match =
    entries.find((entry) => entry.id === selected) ??
    (query.trim() ? entries.find((entry) => matches(query, entry.name)) : undefined);
  const limit = kind === "groups" ? 2 : 3;
  const top = entries.slice(0, limit);
  const candidates = match ? [match, ...top.filter((entry) => entry !== match)] : top;
  const allFit =
    entries.length <= limit && candidates.map((entry) => entry.name).join(" ").length <= 30;
  const pair = candidates.slice(0, 2);
  const preview = allFit
    ? candidates
    : pair.map((entry) => entry.name).join(" ").length <= 18
      ? pair
      : pair.slice(0, 1);
  return (
    <div
      className={cn(
        "pointer-events-none relative z-10 flex min-w-0 items-center gap-1",
        kind === "groups" ? "text-xs font-medium" : "text-meta text-muted-foreground",
      )}
    >
      {preview.map((entry) => (
        <Link
          key={entry.id}
          to={destination(kind)}
          params={{ id: entry.id }}
          title={entry.name}
          className={cn(
            "pointer-events-auto block min-w-0 truncate rounded-md leading-6 hover:text-primary-text hover:underline",
            kind === "members" && "bg-muted px-1.5 text-xs",
            kind === "groups" && "bg-primary-soft px-1.5 text-primary-text",
            entry === match && "font-semibold underline underline-offset-2",
          )}
        >
          {entry.name}
        </Link>
      ))}
      {entries.length > preview.length ? (
        <Dialog>
          <DialogTrigger asChild>
            <button
              type="button"
              className="pointer-events-auto ml-auto inline-flex min-h-7 shrink-0 cursor-pointer items-center rounded-md px-1 text-xs font-semibold whitespace-nowrap text-primary-text hover:bg-primary-soft hover:underline"
            >
              Show all {entries.length}
              <span className="sr-only">
                {" "}
                {kind} for {owner}
              </span>
            </button>
          </DialogTrigger>
          <DialogContent className="grid-cols-[minmax(0,1fr)] gap-3 p-4 sm:p-5">
            <DialogHeader className="gap-1 pr-9 text-left">
              <DialogTitle className="wrap-break-word">
                <GroupName name={owner} />
              </DialogTitle>
              <DialogDescription>
                {entries.length} {kind === "groups" ? "current groups" : "members"}
              </DialogDescription>
            </DialogHeader>
            <AllEntries entries={entries} kind={kind} />
          </DialogContent>
        </Dialog>
      ) : null}
    </div>
  );
}

function AllEntries({ entries, kind }: Pick<Preview, "entries" | "kind">) {
  const [query, setQuery] = useState("");
  const shown = entries.filter((entry) => matches(query, entry.name));
  return (
    <>
      {entries.length > 8 ? (
        <SearchInput
          className="sm:w-full"
          aria-label={"Filter " + kind}
          placeholder={"Filter " + kind}
          value={query}
          onChange={(event) => {
            setQuery(event.target.value);
          }}
        />
      ) : null}
      <ul
        className="grid max-h-[min(55dvh,26rem)] min-w-0 divide-y overflow-y-auto overscroll-contain [scrollbar-width:thin]"
        aria-label={kind === "groups" ? "Current groups" : "Members"}
      >
        {shown.map((entry) => (
          <li key={entry.id} className="min-w-0">
            <DialogClose asChild>
              <Link
                to={destination(kind)}
                params={{ id: entry.id }}
                className="flex min-h-11 items-center gap-3 rounded-sm px-2 py-2 text-sm font-medium hover:bg-hover hover:text-primary-text focus-visible:-outline-offset-2"
              >
                <span className="min-w-0 flex-1 wrap-break-word">
                  <GroupName name={entry.name} />
                </span>
                <ArrowUpRight aria-hidden className="size-4 shrink-0 text-muted-foreground" />
              </Link>
            </DialogClose>
          </li>
        ))}
      </ul>
      {shown.length === 0 ? (
        <p role="status" className="py-2 text-center text-sm text-muted-foreground">
          No matching {kind}.
        </p>
      ) : null}
    </>
  );
}
