import { use, useState, type ReactNode } from "react";
import { ScopeContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { cn } from "@/lib/utils";

/** The photo behind the sign-in pages. It fades in once loaded and never moves anything. */
export function Backdrop() {
  const [loaded, setLoaded] = useState(false);
  return (
    <img
      src="/img/bg.webp"
      alt=""
      aria-hidden
      onLoad={() => {
        setLoaded(true);
      }}
      className={cn(
        "fixed inset-0 -z-10 size-full object-cover opacity-0 transition-opacity duration-[3s] print:hidden",
        loaded && "opacity-100",
      )}
    />
  );
}

/** Gamma's logo and name over a sign-in card, with the name as the page's level 1 heading. */
export function Lockup({ title = "Gamma" }: { title?: string }) {
  return (
    <header className="flex flex-col items-center gap-3 px-6 pt-8 sm:px-8">
      <img src="/img/itlogo.svg" alt="" width={48} height={48} className="size-12" />
      <h1 className="text-center font-mono text-[1.75rem] leading-none font-extrabold tracking-tight">
        {title}
      </h1>
    </header>
  );
}

/**
 * The card of the sign-in pages: Gamma's logo and name, the page, and a footer with messages and
 * links. The card is a busy scope (see lib/busy.ts): its form and the actions of its footer, such
 * as cancelling, are done one at a time. In a scope already, such as the form of a step that saves
 * with the card (see StepCard), it joins that scope instead.
 */
export function SignInCard({
  title = "Gamma",
  children,
  footer,
  wide = false,
}: {
  title?: string;
  children: ReactNode;
  footer?: ReactNode;
  wide?: boolean;
}) {
  const outer = use(ScopeContext);
  return (
    <main
      id="main"
      tabIndex={-1}
      className="flex min-h-dvh items-start justify-center px-4 py-6 outline-none sm:items-center sm:px-6 sm:py-12"
    >
      <Backdrop />
      <article
        className={cn(
          "flex w-full min-w-0 flex-col overflow-hidden rounded-xl border bg-card text-card-foreground shadow-overlay",
          wide ? "max-w-xl" : "max-w-[26.5rem]",
        )}
      >
        <Lockup title={title} />
        <BusyScope scope={outer}>
          <div className="flex flex-col gap-5 px-6 pt-6 pb-8 sm:px-8">{children}</div>
          {footer ? (
            <footer className="flex flex-col gap-4 border-t bg-muted px-6 py-4 text-meta sm:px-8">
              {footer}
            </footer>
          ) : null}
        </BusyScope>
      </article>
    </main>
  );
}

/** A highlighted message in a page, such as an error or a confirmation. */
export function Callout({
  tone = "neutral",
  children,
  className,
}: {
  tone?: "neutral" | "success" | "danger" | "warning";
  children: ReactNode;
  className?: string;
}) {
  return (
    <div
      className={cn(
        "rounded-md border px-3.5 py-3 text-sm leading-5 break-words",
        tone === "neutral" && "bg-card",
        tone === "success" && "border-primary/30 bg-primary-soft text-primary-text",
        tone === "danger" && "border-destructive/30 bg-destructive-soft text-destructive-text",
        tone === "warning" && "border-warning-text/30 bg-warning-soft text-warning-text",
        className,
      )}
    >
      {children}
    </div>
  );
}
