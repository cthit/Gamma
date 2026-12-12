import { useId, useState } from "react";
import { ChevronDown, ChevronUp } from "lucide-react";
import { Button } from "@/components/ui/button";

export function useDirectoryList(count: number, noun: string, limit = 6) {
  const [expanded, setExpanded] = useState(false);
  const id = useId();
  const toggle =
    count > limit ? (
      <Button
        size="sm"
        variant="ghost"
        className="self-start text-primary-text"
        aria-controls={id}
        aria-expanded={expanded}
        onClick={() => {
          setExpanded(!expanded);
        }}
      >
        {expanded ? <ChevronUp aria-hidden /> : <ChevronDown aria-hidden />}
        {expanded ? "Show fewer" : ["Show all", count, noun].join(" ")}
      </Button>
    ) : null;
  return { id, toggle, visible: expanded ? count : limit };
}
