import { useRouter } from "@tanstack/react-router";
import { Search } from "lucide-react";
import { useEffect, useState } from "react";
import {
  buildItems,
  QUICK,
  search,
  type SearchItem,
  type Section,
  type Thumb,
} from "@/components/people/search-items";
import {
  Command,
  CommandEmpty,
  CommandGroup,
  CommandInput,
  CommandItem,
  CommandList,
} from "@/components/ui/command";
import { Dialog, DialogContent, DialogDescription, DialogTitle } from "@/components/ui/dialog";
import { recentSearches, rememberSearch } from "@/lib/recent-searches";
import { samePath } from "@/lib/rpc";
import { useSearchIndex } from "@/lib/search-index";
import { useMe } from "@/lib/session";
import { cn } from "@/lib/utils";

const MOD = /Mac|iPhone|iPad/.test(navigator.userAgent) ? "⌘" : "Ctrl";

/** Opens the search of people, groups, posts and pages. Ctrl K or ⌘ K opens it anywhere. */
export function SearchButton() {
  const [open, setOpen] = useState(false);
  // The index is fetched as soon as someone points at the button, so results are there at once.
  const [wanted, setWanted] = useState(false);

  useEffect(() => {
    function onKeyDown(event: KeyboardEvent) {
      if ((event.metaKey || event.ctrlKey) && event.key.toLowerCase() === "k") {
        event.preventDefault();
        setOpen((current) => !current);
      }
    }
    document.addEventListener("keydown", onKeyDown);
    return () => {
      document.removeEventListener("keydown", onKeyDown);
    };
  }, []);

  return (
    <>
      <button
        type="button"
        aria-haspopup="dialog"
        aria-keyshortcuts="Meta+K Control+K"
        onClick={() => {
          setOpen(true);
        }}
        onPointerEnter={() => {
          setWanted(true);
        }}
        onFocus={() => {
          setWanted(true);
        }}
        className="flex h-10 w-full cursor-pointer items-center gap-2.5 rounded-md border border-border-strong bg-card px-3 text-left text-sm text-muted-foreground shadow-card transition-colors duration-150 hover:border-input/70 hover:text-foreground"
      >
        <Search aria-hidden className="size-4 shrink-0" />
        <span className="truncate">
          Search<span className="max-sm:sr-only"> people, groups, posts</span>
        </span>
        <kbd
          aria-hidden
          className="ml-auto hidden h-5 shrink-0 items-center rounded border bg-muted px-1.5 font-sans text-[0.6875rem] font-medium sm:inline-flex"
        >
          {MOD} K
        </kbd>
      </button>
      <SearchPalette open={open} onOpenChange={setOpen} load={wanted || open} />
    </>
  );
}

/** What is shown before anything is typed: recent choices and the main pages. */
function startSections(items: SearchItem[], userId: string): Section[] {
  const byKey = new Map(items.map((item) => [item.key, item]));
  const pick = (keys: string[]) =>
    keys.map((key) => byKey.get(key)).filter((item): item is SearchItem => item !== undefined);
  return [
    { type: "people" as const, label: "Recent", items: pick(recentSearches(userId)).slice(0, 4) },
    { type: "pages" as const, label: "Pages", items: pick(QUICK) },
  ].filter((section) => section.items.length > 0);
}

function SearchPalette({
  open,
  onOpenChange,
  load,
}: {
  open: boolean;
  onOpenChange: (open: boolean) => void;
  load: boolean;
}) {
  const index = useSearchIndex(load);
  const router = useRouter();
  const userId = useMe().id;
  const [query, setQuery] = useState("");
  const [selected, setSelected] = useState("");

  const items = index.data ? buildItems(index.data) : [];
  const sectionsFor = (text: string) =>
    text.trim() ? search(items, text) : startSections(items, userId);
  const sections = sectionsFor(query);

  function close() {
    onOpenChange(false);
    setQuery("");
    setSelected("");
  }

  function type(text: string) {
    setQuery(text);
    // The best match is chosen when Enter is pressed.
    setSelected(sectionsFor(text)[0]?.items[0]?.key ?? "");
  }

  /** Pages of the web interface open in place; the others load from the server. */
  function choose(item: SearchItem) {
    rememberSearch(userId, item.key);
    close();
    const url = new URL(item.path, window.location.origin);
    // A fuzzy match ("**") is a page the web interface doesn't have.
    const [, params, route] = router.getMatchedRoutes(url.pathname);
    if (!url.hash && route && !params["**"]) {
      void router.navigate({ href: item.path });
    } else {
      window.location.assign(samePath(item.path) ?? "/");
    }
  }

  return (
    <Dialog
      open={open}
      onOpenChange={(next) => {
        if (next) {
          onOpenChange(true);
        } else {
          close();
        }
      }}
    >
      <DialogContent
        showCloseButton={false}
        className="top-[8dvh] translate-y-0 gap-0 overflow-hidden p-0 sm:top-[12dvh] sm:max-w-2xl"
      >
        <DialogTitle className="sr-only">Search everywhere</DialogTitle>
        <DialogDescription className="sr-only">
          Find people, groups, posts and pages. Use the arrow keys to move and Enter to open.
        </DialogDescription>
        <Command
          shouldFilter={false}
          loop
          value={selected}
          onValueChange={setSelected}
          label="Search everywhere"
          className="rounded-none **:data-[slot=command-input-wrapper]:h-12"
        >
          <CommandInput
            value={query}
            onValueChange={type}
            aria-label="Search everywhere"
            placeholder="Search people, groups, posts and pages"
            className="h-12 text-base sm:text-base"
          />
          {/* A fixed height, so the dialog doesn't change size as results come and go. */}
          <CommandList className="h-[min(26rem,60dvh)] max-h-none">
            {index.data ? (
              <>
                <CommandEmpty>Nothing matches “{query}”.</CommandEmpty>
                {sections.map((section) => (
                  <CommandGroup key={section.label} heading={section.label}>
                    {section.items.map((item) => (
                      <CommandItem
                        key={item.key}
                        value={item.key}
                        onSelect={() => {
                          choose(item);
                        }}
                        className="gap-3"
                      >
                        <ItemThumb thumb={item.thumb} />
                        <span className="grid min-w-0">
                          <span className="truncate font-semibold">{item.title}</span>
                          {item.sub ? (
                            <span className="truncate text-xs text-muted-foreground">
                              {item.sub}
                            </span>
                          ) : null}
                        </span>
                      </CommandItem>
                    ))}
                  </CommandGroup>
                ))}
              </>
            ) : (
              <p className="py-6 text-center text-sm text-muted-foreground">
                {index.isError
                  ? "Search isn’t available right now. Try again in a moment."
                  : "Loading…"}
              </p>
            )}
          </CommandList>
          <footer
            aria-hidden
            className="hidden gap-4 border-t bg-muted px-4 py-2 text-xs text-muted-foreground sm:flex"
          >
            <span>
              <Kbd>↑</Kbd>
              <Kbd>↓</Kbd> move
            </span>
            <span>
              <Kbd>↵</Kbd> open
            </span>
            <span className="ml-auto">
              <Kbd>esc</Kbd> close
            </span>
          </footer>
        </Command>
      </DialogContent>
    </Dialog>
  );
}

function Kbd({ children }: { children: string }) {
  return <kbd className="mr-0.5 rounded border bg-card px-1 font-mono">{children}</kbd>;
}

function ItemThumb({ thumb }: { thumb: Thumb }) {
  switch (thumb.kind) {
    case "avatar":
    case "patch":
      return (
        <img
          src={thumb.src}
          alt=""
          width={32}
          height={32}
          loading="lazy"
          className={cn(
            "size-8 shrink-0 rounded-full bg-muted object-cover",
            thumb.kind === "patch" && thumb.old && "grayscale-85 sepia-30",
          )}
        />
      );
    case "banner":
      return (
        <img
          src={thumb.src}
          alt=""
          width={48}
          height={32}
          loading="lazy"
          className={cn(
            "h-8 w-12 shrink-0 rounded-sm bg-muted object-cover",
            thumb.old && "grayscale-85 sepia-30",
          )}
        />
      );
    case "icon":
      return (
        <span
          aria-hidden
          className="flex size-8 shrink-0 items-center justify-center rounded-md border bg-muted font-mono text-muted-foreground"
        >
          {thumb.text}
        </span>
      );
  }
}
