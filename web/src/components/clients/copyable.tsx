import { Copy } from "lucide-react";
import { useEffect, useState } from "react";
import { Button } from "@/components/ui/button";
import { toast } from "@/lib/toast";
import { cn } from "@/lib/utils";

/**
 * Copies a value to the clipboard. Its name says what it copies ("Copy client id"); its label
 * briefly reads "Copied", which screen readers announce.
 */
export function CopyButton({ value, label }: { value: string; label: string }) {
  const [copied, setCopied] = useState(false);

  useEffect(() => {
    if (!copied) return;
    const timer = setTimeout(() => {
      setCopied(false);
    }, 1500);
    return () => {
      clearTimeout(timer);
    };
  }, [copied]);

  async function copy() {
    try {
      await navigator.clipboard.writeText(value);
      setCopied(true);
    } catch {
      toast.error("Could not copy. Select the text and copy it yourself.");
    }
  }

  return (
    <Button
      variant="secondary"
      size="sm"
      aria-label={`Copy ${label}`}
      onClick={() => {
        void copy();
      }}
    >
      <Copy aria-hidden />
      {/* As wide as "Copied", so the button keeps its size. */}
      <span aria-live="polite" className="inline-block min-w-[6ch] text-left">
        {copied ? "Copied" : "Copy"}
      </span>
    </Button>
  );
}

/** A value in JetBrains Mono with a button that copies it. */
export function Copyable({
  value,
  label,
  className,
}: {
  value: string;
  label: string;
  className?: string;
}) {
  return (
    // Above the link that covers a clickable table row, so the button stays usable.
    <span className={cn("relative z-10 flex flex-wrap items-center gap-2", className)}>
      <code className="max-w-full rounded-md border bg-muted px-2 py-0.5 font-mono text-[0.8125rem] leading-6 break-all">
        {value}
      </code>
      <CopyButton value={value} label={label} />
    </span>
  );
}
