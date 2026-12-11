import { Input } from "@/components/ui/input";
import { Field } from "@/lib/forms";
import { fieldErrors } from "@/lib/rpc";

interface Passwords {
  newPassword: string;
  confirmPassword: string;
}

/**
 * A new password and its confirmation. The account's cid goes along for password managers, to
 * save the password with.
 */
export function NewPasswordFields({
  cid,
  values,
  onChange,
  error,
  labels,
}: {
  cid: string;
  values: Passwords;
  onChange: (values: Passwords) => void;
  error: unknown;
  labels: Record<keyof Passwords, string>;
}) {
  const errors = fieldErrors(error);
  return (
    <>
      <input type="hidden" name="username" value={cid} autoComplete="username" />
      {(["newPassword", "confirmPassword"] as const).map((name) => (
        <Field key={name} label={labels[name]} error={errors[name]}>
          {(control) => (
            <Input
              {...control}
              name={name}
              type="password"
              autoComplete="new-password"
              minLength={12}
              required
              value={values[name]}
              onChange={(event) => {
                onChange({ ...values, [name]: event.target.value });
              }}
            />
          )}
        </Field>
      ))}
    </>
  );
}
