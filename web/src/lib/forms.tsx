import type * as React from "react";
import { useId } from "react";
import { Label } from "@/components/ui/label";
import { useSession } from "@/lib/session";
import { isPosted, setPosted, useNativeFormPosted } from "@/lib/native-form-posted";
import { forgetRecentSearches } from "@/lib/recent-searches";
import { CSRF_PARAMETER } from "@/lib/rpc";
import { cn } from "@/lib/utils";

export function CsrfField() {
  const { csrfToken } = useSession();
  return <input type="hidden" name={CSRF_PARAMETER} value={csrfToken} />;
}

export function NativeForm({ children, onSubmit, ...props }: React.ComponentProps<"form">) {
  const busy = useNativeFormPosted();
  return (
    <form
      method="post"
      aria-busy={busy || undefined}
      {...props}
      onSubmit={(event) => {
        if (isPosted()) {
          event.preventDefault();
          return;
        }
        onSubmit?.(event);
        if (event.defaultPrevented) {
          return;
        }
        setPosted(true);
      }}
    >
      <CsrfField />
      {children}
    </form>
  );
}

export function SearchForm(props: Omit<React.ComponentProps<"form">, "onSubmit" | "role">) {
  return (
    <form
      role="search"
      {...props}
      onSubmit={(event) => {
        event.preventDefault();
      }}
    />
  );
}

export function LogoutForm({ children }: { children: React.ReactNode }) {
  return (
    <NativeForm action="/logout" onSubmit={forgetRecentSearches}>
      {children}
    </NativeForm>
  );
}

export function Field({
  label,
  aside,
  error,
  hint,
  className,
  children,
}: {
  label: React.ReactNode;
  aside?: React.ReactNode;
  error?: string | undefined;
  hint?: React.ReactNode;
  className?: string | undefined;
  children: (control: {
    id: string;
    "aria-invalid": boolean | undefined;
    "aria-describedby": string | undefined;
  }) => React.ReactNode;
}) {
  const id = useId();
  const errorId = `${id}-error`;
  const hintId = `${id}-hint`;
  const describedBy = [hint ? hintId : null, error ? errorId : null].filter(Boolean).join(" ");
  return (
    <div className={cn("flex min-w-0 flex-col gap-1.5", className)}>
      {aside ? (
        <div className="flex flex-wrap items-baseline justify-between gap-x-2">
          <Label htmlFor={id}>{label}</Label>
          {aside}
        </div>
      ) : (
        <Label htmlFor={id}>{label}</Label>
      )}
      {children({
        id,
        "aria-invalid": error ? true : undefined,
        "aria-describedby": describedBy || undefined,
      })}
      {hint ? (
        <p id={hintId} className="text-xs text-muted-foreground">
          {hint}
        </p>
      ) : null}
      {error ? <FieldError id={errorId}>{error}</FieldError> : null}
    </div>
  );
}

export function FieldError({
  id,
  children,
}: {
  id?: string | undefined;
  children: React.ReactNode;
}) {
  return (
    <p id={id} className="text-sm font-medium text-destructive-text">
      {children}
    </p>
  );
}
