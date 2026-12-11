import { NativeSelect, NativeSelectOption } from "@/components/ui/native-select";
import { Field } from "@/lib/forms";
import type { FieldErrors } from "@/lib/rpc";

const FIRST_YEAR = 2001;

/** Every year someone can have started at IT, newest first. */
function years() {
  const now = new Date().getFullYear();
  return Array.from({ length: now - FIRST_YEAR + 1 }, (_, i) => now - i);
}

export function AcceptanceYearField({
  label,
  defaultValue,
  errors,
}: {
  label: string;
  defaultValue: number;
  errors: FieldErrors<"acceptanceYear">;
}) {
  return (
    <Field label={label} error={errors.acceptanceYear}>
      {(control) => (
        <NativeSelect {...control} name="acceptanceYear" defaultValue={String(defaultValue)}>
          {years().map((year) => (
            <NativeSelectOption key={year} value={year}>
              {year}
            </NativeSelectOption>
          ))}
        </NativeSelect>
      )}
    </Field>
  );
}

export function LanguageField({
  label,
  defaultValue,
  errors,
}: {
  label: string;
  defaultValue: string;
  errors: FieldErrors<"language">;
}) {
  return (
    <Field label={label} error={errors.language}>
      {(control) => (
        <NativeSelect {...control} name="language" defaultValue={defaultValue}>
          <NativeSelectOption value="SV">Swedish</NativeSelectOption>
          <NativeSelectOption value="EN">English</NativeSelectOption>
        </NativeSelect>
      )}
    </Field>
  );
}
