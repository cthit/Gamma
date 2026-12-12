import { useQuery } from "@tanstack/react-query";
import { groupFormOptionsQuery } from "@/components/groups/queries";
import { isAlumni } from "@/components/groups/alumni";
import { Input } from "@/components/ui/input";
import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { Field } from "@/lib/forms";
import type { FieldErrors } from "@/lib/rpc";

export interface SuperGroupFormState {
  name: string;
  prettyName: string;
  svDescription: string;
  enDescription: string;
  type: string;
  alumniOf: string;
}

const textFields = [
  { field: "name", label: "Name" },
  { field: "prettyName", label: "Pretty name" },
  { field: "svDescription", label: "Swedish description" },
  { field: "enDescription", label: "English description" },
] as const;

/** The fields of the create and edit forms of a super group. */
export function SuperGroupFormFields({
  state,
  onChange,
  types,
  errors,
  id,
}: {
  id?: string;
  state: SuperGroupFormState;
  onChange: (change: Partial<SuperGroupFormState>) => void;
  types: string[];
  errors: FieldErrors<keyof SuperGroupFormState>;
}) {
  const alumni = isAlumni(state.type);
  const choices = useQuery({ ...groupFormOptionsQuery(), enabled: alumni });
  const targets =
    choices.data?.superGroups.filter((group) => group.id !== id && !isAlumni(group.type)) ?? [];
  return (
    <>
      {textFields.map(({ field, label }) => (
        <Field key={field} label={label} error={errors[field]}>
          {(control) => (
            <Input
              {...control}
              name={field}
              autoComplete="off"
              value={state[field]}
              onChange={(event) => {
                onChange({ [field]: event.currentTarget.value });
              }}
            />
          )}
        </Field>
      ))}
      <Field label="Type" error={errors.type}>
        {(control) => (
          <NativeSelect
            {...control}
            name="type"
            required
            value={state.type}
            onChange={(event) => {
              onChange({ type: event.currentTarget.value });
            }}
          >
            {types.map((type) => (
              <NativeSelectOption key={type} value={type}>
                {type}
              </NativeSelectOption>
            ))}
          </NativeSelect>
        )}
      </Field>
      {alumni ? (
        <Field label="Alumni of" error={errors.alumniOf}>
          {(control) => (
            <>
              <NativeSelect
                {...control}
                name="alumniOf"
                value={state.alumniOf}
                disabled={!choices.data}
                onChange={(event) => {
                  onChange({ alumniOf: event.currentTarget.value });
                }}
              >
                <NativeSelectOption value="">
                  {choices.status === "pending" ? "Loading groups…" : "No link"}
                </NativeSelectOption>
                {state.alumniOf && !targets.some((group) => group.id === state.alumniOf) ? (
                  <NativeSelectOption value={state.alumniOf}>
                    {choices.status === "pending" ? "Loading…" : "Group unavailable"}
                  </NativeSelectOption>
                ) : null}
                {targets.map((group) => (
                  <NativeSelectOption key={group.id} value={group.id}>
                    {group.prettyName}
                  </NativeSelectOption>
                ))}
              </NativeSelect>
              <p className="text-meta text-muted-foreground">
                {choices.status === "error" && !choices.data
                  ? "Groups could not be loaded. Reopen this form to try again."
                  : "Show past rosters in this group’s yearbook. Membership stays separate."}
              </p>
            </>
          )}
        </Field>
      ) : null}
    </>
  );
}
