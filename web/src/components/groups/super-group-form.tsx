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
}: {
  state: SuperGroupFormState;
  onChange: (change: Partial<SuperGroupFormState>) => void;
  types: string[];
  errors: FieldErrors<keyof SuperGroupFormState>;
}) {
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
    </>
  );
}
