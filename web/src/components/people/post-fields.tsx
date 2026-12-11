import { Input } from "@/components/ui/input";
import { Field } from "@/lib/forms";
import type { PostValues } from "@/components/people/post-values";
import type { FieldErrors } from "@/lib/rpc";

/** The names of a post and the prefix of its email address. */
export function PostFields({
  defaults,
  errors,
}: {
  defaults?: PostValues;
  errors: FieldErrors<keyof PostValues>;
}) {
  return (
    <>
      <Field label="Swedish name" error={errors.svName}>
        {(control) => (
          <Input {...control} name="svName" defaultValue={defaults?.svName} autoComplete="off" />
        )}
      </Field>
      <Field label="English name" error={errors.enName}>
        {(control) => (
          <Input {...control} name="enName" defaultValue={defaults?.enName} autoComplete="off" />
        )}
      </Field>
      <Field label="Email prefix" error={errors.emailPrefix}>
        {(control) => (
          <Input
            {...control}
            name="emailPrefix"
            defaultValue={defaults?.emailPrefix}
            autoComplete="off"
          />
        )}
      </Field>
    </>
  );
}
