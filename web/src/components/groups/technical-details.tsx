import { CopyableId } from "@/components/copyable";

export function GroupTechnicalDetails({
  value,
  label,
}: {
  value: string;
  label: "Group ID" | "Super group ID";
}) {
  return (
    <details key={value} className="min-w-0 print:hidden">
      <summary className="w-fit cursor-pointer rounded-md py-1 text-sm font-medium text-muted-foreground hover:text-foreground focus-visible:outline-ring">
        Technical details
      </summary>
      <div className="mt-2 flex flex-wrap items-center gap-x-4 gap-y-1">
        <span className="text-sm font-medium">{label}</span>
        <CopyableId value={value} label={label.toLowerCase()} />
      </div>
    </details>
  );
}
