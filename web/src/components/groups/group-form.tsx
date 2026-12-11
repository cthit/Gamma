import { Plus } from "lucide-react";
import { useId, useRef } from "react";
import { FormFields } from "@/components/form-actions";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { UserPicker } from "@/components/user-picker";
import {
  rowKey,
  type GroupFieldErrors,
  type GroupFormState,
  type MemberRow,
} from "@/components/groups/group-form-state";
import { YearKind, type GetGroupFormOptionsResponse } from "@/gen/gamma/web/v1/groups_pb";
import { Field, FieldError } from "@/lib/forms";
import { cn } from "@/lib/utils";

/** "25" for one year, "25/26" for two, like Gamma names groups. */
function yearsLabel(kind: YearKind, start: number) {
  if (kind === YearKind.NONE || Number.isNaN(start)) return "";
  const short = (year: number) => String(year % 100).padStart(2, "0");
  return kind === YearKind.TWO ? `${short(start)}/${short(start + 1)}` : short(start);
}

const kinds = [
  { kind: YearKind.ONE, value: "one", label: "One year" },
  { kind: YearKind.TWO, value: "two", label: "Two years" },
  { kind: YearKind.NONE, value: "none", label: "None" },
] as const;

/**
 * The year of a group: one year (25), two years (24/25) or none, with the second year and the name
 * people will see, such as "digIT 25", as the admin types.
 */
function YearFields({
  state,
  onChange,
  error,
}: {
  state: GroupFormState;
  onChange: (change: Partial<GroupFormState>) => void;
  error?: string | undefined;
}) {
  const id = useId();
  const start = Number.parseInt(state.yearStart, 10);
  const years = yearsLabel(state.yearKind, start);
  const base = state.prettyName.trim();
  const none = state.yearKind === YearKind.NONE;
  return (
    <fieldset className="flex min-w-0 flex-col gap-2">
      <legend className="mb-1.5 text-sm leading-5 font-medium">Year</legend>
      <div className="inline-flex w-fit max-w-full gap-1 rounded-lg border bg-muted p-1">
        {kinds.map((option) => (
          <label
            key={option.value}
            className={cn(
              "relative inline-flex h-10 cursor-pointer items-center rounded-md px-3 text-sm font-medium text-muted-foreground transition-colors duration-150 hover:text-foreground sm:h-8",
              "has-[:focus-visible]:outline-2 has-[:focus-visible]:outline-offset-2 has-[:focus-visible]:outline-ring",
              state.yearKind === option.kind &&
                "bg-card text-foreground shadow-card ring-1 ring-input hover:text-foreground",
            )}
          >
            <input
              type="radio"
              name="yearKind"
              value={option.value}
              checked={state.yearKind === option.kind}
              onChange={() => {
                onChange({ yearKind: option.kind });
              }}
              className="pointer-events-none absolute opacity-0"
            />
            {option.label}
          </label>
        ))}
      </div>
      {/* Hidden without years; disabled, a leftover year is not sent. */}
      <div className={cn("flex items-center gap-3", none && "hidden")}>
        <label className="sr-only" htmlFor={`${id}-start`}>
          First year
        </label>
        <Input
          id={`${id}-start`}
          name="yearStart"
          type="number"
          inputMode="numeric"
          min={1990}
          max={2199}
          disabled={none}
          value={state.yearStart}
          onChange={(event) => {
            onChange({ yearStart: event.currentTarget.value });
          }}
          aria-invalid={error ? true : undefined}
          aria-describedby={error ? `${id}-error` : undefined}
          className="w-28 tabular-nums"
        />
        {state.yearKind === YearKind.TWO && !Number.isNaN(start) ? (
          <span aria-hidden className="text-muted-foreground tabular-nums">
            – {start + 1}
          </span>
        ) : null}
      </div>
      {base ? (
        <output className="text-meta text-muted-foreground tabular-nums">
          {`${base} ${years}`.trim()}
        </output>
      ) : null}
      {error ? <FieldError id={`${id}-error`}>{error}</FieldError> : null}
    </fieldset>
  );
}

/**
 * The fields of the create and edit forms of a group. `superGroupFirst` puts the super group at the
 * top, where picking one fills in the rest on the create form.
 *
 * `errors` are those of the request that failed last, and `sentRows` the keys of the members' rows
 * it sent, in order: Gamma names the errors of a member by its place in the request, and rows may
 * have been removed or added since, so each error is shown under the row that it is about.
 */
export function GroupFormFields({
  state,
  onChange,
  options,
  errors,
  sentRows,
  superGroupFirst,
  onSuperGroupChange,
}: {
  state: GroupFormState;
  onChange: (change: Partial<GroupFormState>) => void;
  options: GetGroupFormOptionsResponse;
  errors: GroupFieldErrors;
  sentRows: readonly string[];
  superGroupFirst?: boolean;
  onSuperGroupChange?: (superGroupId: string) => void;
}) {
  const superGroup = (
    <Field label="Super group" error={errors.superGroupId}>
      {(control) => (
        <NativeSelect
          {...control}
          name="superGroupId"
          value={state.superGroupId}
          onChange={(event) => {
            const superGroupId = event.currentTarget.value;
            onChange({ superGroupId });
            onSuperGroupChange?.(superGroupId);
          }}
        >
          {options.superGroups.map((option) => (
            <NativeSelectOption key={option.id} value={option.id}>
              {option.prettyName}
            </NativeSelectOption>
          ))}
        </NativeSelect>
      )}
    </Field>
  );

  return (
    <>
      {superGroupFirst ? superGroup : null}
      <FormFields columns={2}>
        <Field label="Name" error={errors.name}>
          {(control) => (
            <Input
              {...control}
              name="name"
              autoComplete="off"
              value={state.name}
              onChange={(event) => {
                onChange({ name: event.currentTarget.value });
              }}
            />
          )}
        </Field>
        <Field label="Pretty name" error={errors.prettyName}>
          {(control) => (
            <Input
              {...control}
              name="prettyName"
              autoComplete="off"
              value={state.prettyName}
              onChange={(event) => {
                onChange({ prettyName: event.currentTarget.value });
              }}
            />
          )}
        </Field>
      </FormFields>
      <YearFields state={state} onChange={onChange} error={errors.yearStart} />
      {superGroupFirst ? null : superGroup}
      <MembersEditor
        members={state.members}
        onChange={(members) => {
          onChange({ members });
        }}
        posts={options.posts}
        errors={errors}
        sentRows={sentRows}
      />
    </>
  );
}

function MembersEditor({
  members,
  onChange,
  posts,
  errors,
  sentRows,
}: {
  members: MemberRow[];
  onChange: (members: MemberRow[]) => void;
  posts: GetGroupFormOptionsResponse["posts"];
  errors: GroupFieldErrors;
  sentRows: readonly string[];
}) {
  const addRef = useRef<HTMLButtonElement>(null);
  // Where each row was in the request that failed.
  const sentAt = new Map(sentRows.map((key, i) => [key, i]));
  const rowError = (key: string, field: "" | ".unofficialPostName") => {
    const i = sentAt.get(key);
    return i === undefined ? undefined : errors[`members[${i}]${field}`];
  };

  function update(key: string, change: Partial<MemberRow>) {
    onChange(members.map((member) => (member.key === key ? { ...member, ...change } : member)));
  }

  return (
    <div className="flex flex-col gap-4">
      {members.map((member) => (
        <MemberRowFields
          key={member.key}
          member={member}
          posts={posts}
          error={rowError(member.key, "")}
          nameError={rowError(member.key, ".unofficialPostName")}
          onChange={(change) => {
            update(member.key, change);
          }}
          onRemove={() => {
            onChange(members.filter((other) => other.key !== member.key));
            // The row and its button are gone; keep the focus in the form.
            addRef.current?.focus();
          }}
        />
      ))}
      <Button
        ref={addRef}
        variant="secondary"
        className="w-fit"
        onClick={() => {
          onChange([
            ...members,
            { key: rowKey(), postId: posts[0]?.id ?? "", unofficialPostName: "" },
          ]);
        }}
      >
        <Plus aria-hidden />
        Add member
      </Button>
    </div>
  );
}

function MemberRowFields({
  member,
  posts,
  error,
  nameError,
  onChange,
  onRemove,
}: {
  member: MemberRow;
  posts: GetGroupFormOptionsResponse["posts"];
  error?: string | undefined;
  nameError?: string | undefined;
  onChange: (change: Partial<MemberRow>) => void;
  onRemove: () => void;
}) {
  const id = useId();
  const isNew = member.nick === undefined;
  return (
    <div className="rounded-lg border bg-muted p-4">
      {isNew ? (
        <div className="mb-4 flex flex-col gap-1.5">
          <span aria-hidden className="text-sm leading-5 font-medium">
            User
          </span>
          <UserPicker
            label="User"
            required
            value={member.userId}
            onChange={(userId) => {
              onChange({ userId });
            }}
            invalid={Boolean(error)}
            describedBy={error ? `${id}-error` : undefined}
          />
        </div>
      ) : (
        <p className="mb-3 font-semibold">{member.nick}</p>
      )}
      <div className="flex flex-wrap items-end gap-3">
        <Field label="Post" className="min-w-48 flex-1">
          {(control) => (
            <NativeSelect
              {...control}
              aria-invalid={error ? true : undefined}
              aria-describedby={error ? `${id}-error` : undefined}
              value={member.postId}
              onChange={(event) => {
                onChange({ postId: event.currentTarget.value });
              }}
            >
              {posts.map((post) => (
                <NativeSelectOption key={post.id} value={post.id}>
                  {post.enName}
                </NativeSelectOption>
              ))}
            </NativeSelect>
          )}
        </Field>
        <Field label="Unofficial post name" error={nameError} className="min-w-48 flex-1">
          {(control) => (
            <Input
              {...control}
              autoComplete="off"
              value={member.unofficialPostName}
              onChange={(event) => {
                onChange({ unofficialPostName: event.currentTarget.value });
              }}
            />
          )}
        </Field>
        <Button
          variant="secondary"
          aria-label={`Delete ${member.nick ?? "new member"}`}
          onClick={onRemove}
        >
          Delete
        </Button>
      </div>
      {error ? (
        <div className="mt-2">
          <FieldError id={`${id}-error`}>{error}</FieldError>
        </div>
      ) : null}
    </div>
  );
}
