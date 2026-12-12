import type { MessageInitShape } from "@bufbuild/protobuf";
import { YearKind, type GroupFieldsSchema } from "@/gen/gamma/web/v1/groups_pb";
import type { FieldErrors } from "@/lib/rpc";

export interface MemberRow {
  key: string;
  userId?: string | undefined;
  nick?: string;
  postId: string;
  unofficialPostName: string;
}

export interface GroupFormState {
  name: string;
  prettyName: string;
  yearKind: YearKind;
  yearStart: string;
  superGroupId: string;
  members: MemberRow[];
}

let nextKey = 0;
export function rowKey() {
  nextKey += 1;
  return `member-${nextKey}`;
}

export function toGroupFields(state: GroupFormState): MessageInitShape<typeof GroupFieldsSchema> {
  const year = Number.parseInt(state.yearStart, 10);
  return {
    name: state.name,
    prettyName: state.prettyName,
    yearKind: state.yearKind,
    yearStart: state.yearKind === YearKind.NONE || Number.isNaN(year) ? undefined : year,
    superGroupId: state.superGroupId,
    members: state.members.map((member) => ({
      userId: member.userId ?? "",
      postId: member.postId,
      unofficialPostName: member.unofficialPostName,
    })),
  };
}

export type GroupFieldErrors = FieldErrors<
  | "superGroupId"
  | "name"
  | "prettyName"
  | "yearStart"
  | `members[${number}]`
  | `members[${number}].unofficialPostName`
>;
