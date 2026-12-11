import { Copy } from "lucide-react";
import { useState } from "react";
import { Button } from "@/components/ui/button";

/** Copies a secret, such as a recovery key. Its label says "Copied" for a moment afterwards. */
export function CopyButton({ value, label }: { value: string; label: string }) {
  const [copied, setCopied] = useState(false);

  async function copy() {
    await navigator.clipboard.writeText(value);
    setCopied(true);
    setTimeout(() => {
      setCopied(false);
    }, 1500);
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
      {/* As wide as its longest text, so the button keeps its size. */}
      <span aria-live="polite" className="min-w-[6ch] text-left">
        {copied ? "Copied" : "Copy"}
      </span>
    </Button>
  );
}
