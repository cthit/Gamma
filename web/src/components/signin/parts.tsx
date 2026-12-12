import { TriangleAlert } from "lucide-react";
import { useEffect, useId, useRef, type ReactNode } from "react";
import { Callout } from "@/components/sign-in-card";
import { Button } from "@/components/ui/button";
import { Checkbox } from "@/components/ui/checkbox";
import { Input } from "@/components/ui/input";
import { Field, LogoutForm } from "@/lib/forms";
import { cn } from "@/lib/utils";

export const THROTTLED =
  "Too many sign-in attempts have been made from your network. Try again later.";

export function CodeField({
  error,
  defaultValue,
}: {
  error?: string | undefined;
  defaultValue?: string;
}) {
  const inputRef = useRef<HTMLInputElement>(null);
  useEffect(() => {
    inputRef.current?.focus();
  }, []);
  return (
    <Field label="Six digit code" error={error}>
      {(control) => (
        <Input
          {...control}
          ref={inputRef}
          name="code"
          type="text"
          inputMode="numeric"
          autoComplete="one-time-code"
          pattern="[0-9 ]*"
          maxLength={7}
          required
          defaultValue={defaultValue}
          className="h-12 max-w-44 font-mono text-xl tracking-[0.25em] sm:text-xl"
        />
      )}
    </Field>
  );
}

export function CheckboxChoice({
  name,
  label,
  checked,
  onCheckedChange,
}: {
  name: string;
  label: ReactNode;
  checked?: boolean;
  onCheckedChange?: (checked: boolean) => void;
}) {
  const id = useId();
  return (
    <div className="flex items-start gap-3">
      <Checkbox
        id={id}
        name={name}
        className="mt-0.5 size-5"
        checked={checked}
        onCheckedChange={
          onCheckedChange
            ? (value) => {
                onCheckedChange(value === true);
              }
            : undefined
        }
      />
      <label htmlFor={id} className="cursor-pointer">
        {label}
      </label>
    </div>
  );
}

export function FormError({ children }: { children?: ReactNode }) {
  if (!children) {
    return null;
  }
  return (
    <p
      role="alert"
      className="flex items-start gap-2 rounded-md border border-destructive/30 bg-destructive-soft px-3.5 py-3 text-sm leading-5 font-medium break-words text-destructive-text"
    >
      <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0" />
      <span>{children}</span>
    </p>
  );
}

export function FlagMessages<Flag extends string>({
  flags,
  messages,
}: {
  flags: readonly Flag[];
  messages: Partial<
    Record<Flag, { tone: "neutral" | "success" | "danger" | "warning"; text: ReactNode }>
  >;
}) {
  const shown = flags.flatMap((flag) => {
    const message = messages[flag];
    return message ? [{ flag, ...message }] : [];
  });
  if (shown.length === 0) {
    return null;
  }
  return (
    <div className="flex flex-col gap-2">
      {shown.map(({ flag, tone, text }) => (
        <Callout key={flag} tone={tone}>
          <p role={tone === "danger" ? undefined : "status"}>{text}</p>
        </Callout>
      ))}
    </div>
  );
}

export function CancelAndSignOut() {
  return (
    <LogoutForm>
      <Button type="submit" variant="secondary" className="w-full">
        Cancel and sign out
      </Button>
    </LogoutForm>
  );
}

export function Divider({ children }: { children: ReactNode }) {
  return (
    <p className="flex items-center gap-3 text-meta text-muted-foreground before:h-px before:grow before:bg-border after:h-px after:grow after:bg-border">
      {children}
    </p>
  );
}

export function FooterLinks({ children, className }: { children: ReactNode; className?: string }) {
  return (
    <nav
      aria-label="Account"
      className={cn(
        "flex flex-wrap justify-between gap-x-6 gap-y-1 font-medium [&_a]:inline-flex [&_a]:min-h-10 [&_a]:items-center sm:[&_a]:min-h-6",
        className,
      )}
    >
      {children}
    </nav>
  );
}

export function StepHeading({ children }: { children: ReactNode }) {
  return <h2 className="text-heading">{children}</h2>;
}

export function SubHeading({ children }: { children: ReactNode }) {
  return <h3 className="mt-1 text-body font-semibold">{children}</h3>;
}
