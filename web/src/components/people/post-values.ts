import { formValues } from "@/lib/form-submit";

const postFields = ["svName", "enName", "emailPrefix"] as const;

export type PostValues = Record<(typeof postFields)[number], string>;

export function postValues(form: HTMLFormElement): PostValues {
  return formValues(form, postFields);
}
