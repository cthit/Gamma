import { Copy } from "lucide-react";
import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";

export function Copyable({ value, label }: { value: string; label: string }) {
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    if (!copied) return;
    const timeout = setTimeout(() => {
      setCopied(false);
    }, 1500);
    return () => {
      clearTimeout(timeout);
    };
  }, [copied]);

  async function copy() {
    try {
      await navigator.clipboard.writeText(value);
      setCopied(true);
    } catch {
      setCopied(false);
    }
  }

  return (
    <span className="flex min-w-0 flex-wrap items-center gap-2">
      <code className="min-w-0 rounded-md border bg-muted px-2 py-0.5 font-mono text-meta break-all">
        {value}
      </code>
      <Button
        type="button"
        variant="secondary"
        size="sm"
        aria-label={`Copy ${label}`}
        onClick={() => {
          void copy();
        }}
      >
        <Copy aria-hidden />
        <span aria-live="polite" className="inline-block w-[6ch] text-left">
          {copied ? "Copied" : "Copy"}
        </span>
      </Button>
    </span>
  );
}
