import type { ReactNode } from "react";

const graphemes = new Intl.Segmenter("sv");

export function GroupName({ name }: { name: string }) {
  const parts: ReactNode[] = [];
  for (const word of name.split(/(\s+)/u)) {
    if (word.length <= 18) {
      parts.push(word);
      continue;
    }
    const letters = Array.from(graphemes.segment(word), (entry) => entry.segment);
    const length = Math.ceil(letters.length / Math.ceil(letters.length / 12));
    for (let i = 0; i < letters.length; i += length) {
      if (i) parts.push(<wbr key={parts.length} />);
      parts.push(letters.slice(i, i + length).join(""));
    }
  }
  return (
    <span className="inline-block min-w-0 max-w-full wrap-break-word text-balance">{parts}</span>
  );
}
