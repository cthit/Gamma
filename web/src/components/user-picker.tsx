import { Search } from "lucide-react";
import { useId, useRef, useState, type KeyboardEvent } from "react";
import type { SearchPerson } from "@/gen/gamma/web/v1/search_pb";
import { useBusy } from "@/lib/busy";
import { matchesPerson, useSearchIndex } from "@/lib/search-index";
import { cn } from "@/lib/utils";

const MAX_SHOWN = 50;

/**
 * Picks a person out of everyone in Gamma: type a nick, a name or a cid and pick from the matches.
 * A combobox with a listbox of options, which the keyboard and screen readers can use.
 *
 * `people` limits who can be picked; everyone in the search index by default.
 */
export function UserPicker({
  label = "User",
  value,
  onChange,
  people: allowed,
  required,
  invalid,
  describedBy,
  id: givenId,
  className,
}: {
  label?: string | undefined;
  value: string | undefined;
  onChange: (userId: string | undefined) => void;
  people?: SearchPerson[];
  required?: boolean;
  invalid?: boolean;
  describedBy?: string | undefined;
  id?: string;
  className?: string;
}) {
  const index = useSearchIndex();
  const people = allowed ?? index.data?.people ?? [];
  const chosen = people.find((person) => person.id === value);
  const ownId = useId();
  const id = givenId ?? ownId;
  const listId = `${id}-list`;
  const inputRef = useRef<HTMLInputElement>(null);

  const [query, setQuery] = useState<string | undefined>(undefined);
  const text = query ?? chosen?.nick ?? "";
  const typed = query !== undefined && query.trim() !== "" && query.trim() !== chosen?.nick;
  const hits = typed ? people.filter((person) => matchesPerson(query, person)) : people;
  const shown = hits.slice(0, MAX_SHOWN);
  // While the form saves, the input is disabled and nothing can be picked from the popup either.
  const busy = useBusy();
  const {
    open: openWhenIdle,
    setOpen,
    active,
    setActive,
    choose,
    close,
    onKeyDown,
  } = usePickerKeys({
    shown,
    typed,
    onChoose: (person) => {
      onChange(person.id);
    },
    onClose: () => {
      setQuery(undefined);
    },
  });
  const open = openWhenIdle && !busy;

  return (
    <div className={cn("relative", className)}>
      <Search
        aria-hidden
        className="pointer-events-none absolute top-1/2 left-3 size-4 -translate-y-1/2 text-muted-foreground"
      />
      <input
        ref={inputRef}
        id={id}
        type="text"
        role="combobox"
        aria-label={label}
        aria-autocomplete="list"
        aria-expanded={open}
        aria-controls={listId}
        aria-activedescendant={open && active >= 0 ? `${listId}-${active}` : undefined}
        aria-invalid={invalid ? true : undefined}
        aria-describedby={describedBy}
        required={required}
        autoComplete="off"
        spellCheck={false}
        placeholder="Search by name, nick or cid"
        value={text}
        onFocus={(event) => {
          event.currentTarget.select();
          setOpen(true);
        }}
        onClick={() => {
          setOpen(true);
        }}
        onChange={(event) => {
          const next = event.currentTarget.value;
          setQuery(next);
          setOpen(true);
          setActive(next.trim() ? 0 : -1);
          if (!next.trim()) onChange(undefined);
        }}
        onKeyDown={onKeyDown}
        onBlur={close}
        className="h-10 w-full rounded-md border border-input bg-card pr-3 pl-9 text-base shadow-card transition-[color,box-shadow] duration-150 outline-none placeholder:text-muted-foreground focus-visible:border-ring focus-visible:ring-[3px] focus-visible:ring-ring/25 aria-invalid:border-destructive sm:text-sm"
      />
      <PickerPopup
        open={open}
        label={label}
        listId={listId}
        shown={shown}
        more={hits.length - shown.length}
        active={active}
        loading={index.status === "pending" && !allowed}
        onChoose={choose}
      />
    </div>
  );
}

/**
 * Choosing with the keyboard from the search box, which keeps the focus: the arrows move through
 * the options, Enter and Tab choose, Escape closes.
 */
function usePickerKeys({
  shown,
  typed,
  onChoose,
  onClose,
}: {
  shown: SearchPerson[];
  typed: boolean;
  onChoose: (person: SearchPerson) => void;
  onClose: () => void;
}) {
  const [open, setOpen] = useState(false);
  const [active, setActive] = useState(-1);

  function close() {
    onClose();
    setOpen(false);
    setActive(-1);
  }

  function choose(person: SearchPerson | undefined) {
    if (!person) return;
    onChoose(person);
    close();
  }

  function move(step: number) {
    if (!open) {
      setOpen(true);
      return;
    }
    if (shown.length === 0) return;
    setActive((current) => (current + step + shown.length) % shown.length);
  }

  function onKeyDown(event: KeyboardEvent<HTMLInputElement>) {
    if (event.key === "ArrowDown" || event.key === "ArrowUp") {
      event.preventDefault();
      move(event.key === "ArrowDown" ? 1 : -1);
    } else if (event.key === "Enter") {
      if (open && active >= 0) {
        event.preventDefault();
        choose(shown[active]);
      } else if (open) {
        close();
      }
    } else if (event.key === "Escape" && open) {
      event.preventDefault();
      event.stopPropagation();
      close();
    } else if (event.key === "Tab" && open && typed && active >= 0) {
      choose(shown[active]);
    }
  }

  return { open, setOpen, active, setActive, choose, close, onKeyDown };
}

/** The popup of the combobox: the listbox, and what to do when it shows no one. */
function PickerPopup({
  open,
  label,
  listId,
  shown,
  more,
  active,
  loading,
  onChoose,
}: {
  open: boolean;
  label: string;
  listId: string;
  shown: SearchPerson[];
  /** How many more match than are shown. */
  more: number;
  active: number;
  loading: boolean;
  onChoose: (person: SearchPerson) => void;
}) {
  return (
    <div
      role="presentation"
      hidden={!open}
      // Keeps the focus in the search box while choosing with the mouse.
      onMouseDown={(event) => {
        event.preventDefault();
      }}
      className="absolute inset-x-0 top-full z-50 mt-1 max-h-72 overflow-y-auto rounded-md border bg-popover p-1 shadow-overlay"
    >
      <div id={listId} role="listbox" aria-label={label}>
        {shown.map((person, i) => (
          <div
            key={person.id}
            id={`${listId}-${i}`}
            role="option"
            aria-selected={i === active}
            tabIndex={-1}
            // The keyboard chooses from the search box (see onKeyDown), which keeps the focus.
            onMouseDown={(event) => {
              event.preventDefault();
              onChoose(person);
            }}
            className={cn(
              "flex cursor-pointer flex-col rounded-sm px-3 py-1.5",
              i === active ? "bg-accent text-accent-foreground" : "hover:bg-hover",
            )}
          >
            <span className="font-semibold">{person.nick}</span>
            <span className="text-meta text-muted-foreground">
              {person.firstName} {person.lastName} · {person.cid}
            </span>
          </div>
        ))}
      </div>
      {shown.length === 0 ? (
        <div className="px-3 py-2 text-sm text-muted-foreground">
          {loading ? "Loading people…" : "No one found"}
        </div>
      ) : more > 0 ? (
        <div className="px-3 py-2 text-sm text-muted-foreground">{more} more, keep typing</div>
      ) : null}
    </div>
  );
}
