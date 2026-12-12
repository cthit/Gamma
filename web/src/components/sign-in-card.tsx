import { MOTTO } from "@/lib/brand";
import { use, type ReactNode } from "react";
import { ScopeContext } from "@/lib/busy";
import { BusyScope } from "@/lib/busy-scope";
import { cn } from "@/lib/utils";

export function Backdrop() {
  return (
    <img
      src="/img/bg.webp"
      alt=""
      aria-hidden
      fetchPriority="high"
      className="fixed inset-0 -z-20 size-full object-cover print:hidden"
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
  login = false,
}: {
  title?: string;
  children: ReactNode;
  footer?: ReactNode;
  wide?: boolean;
  login?: boolean;
}) {
  const outer = use(ScopeContext);
  return (
    <main
      id="main"
      tabIndex={-1}
      className={cn(
        "flex min-h-dvh flex-col items-center justify-center gap-5 px-4 py-6 outline-none sm:px-6 sm:py-12",
        login && "mx-auto w-full max-w-[68rem] lg:flex-row lg:justify-between lg:gap-12 lg:px-12",
      )}
    >
      <Backdrop />
      <div aria-hidden className="fixed inset-0 -z-10 bg-slate-950/40 print:hidden" />
      {login ? (
        <header className="flex shrink-0 items-center gap-3 text-white [text-shadow:0_1px_8px_rgb(0_0_0/0.35)] lg:flex-col lg:items-start lg:gap-5">
          <div className="flex items-center gap-3 lg:gap-5">
            <img
              src="/img/itlogo.svg"
              alt=""
              width={76}
              height={76}
              className="size-11 rounded-full bg-white shadow-raised lg:size-[4.75rem]"
            />
            <h1 className="font-mono text-3xl leading-none font-extrabold tracking-tight lg:text-6xl">
              Gamma
            </h1>
          </div>
          <p className="hidden text-lg font-medium tracking-wide lg:flex lg:items-center lg:gap-3">
            <span className="h-px w-9 bg-white/80" aria-hidden />
            {MOTTO}
          </p>
        </header>
      ) : null}
      <article
        className={cn(
          "flex w-full min-w-0 flex-col overflow-hidden rounded-xl border bg-card text-card-foreground shadow-overlay",
          wide ? "max-w-xl" : "max-w-[27rem]",
          login && "lg:shrink-0",
        )}
      >
        {login ? (
          <header className="flex flex-col gap-1 px-5 pt-6 sm:px-8 sm:pt-8">
            <h2 className="text-title">Sign in</h2>
            <p className="text-sm text-muted-foreground">IT student division at Chalmers</p>
          </header>
        ) : (
          <Lockup title={title} />
        )}
        <BusyScope scope={outer}>
          <div className="flex flex-col gap-5 px-5 py-6 sm:px-8 sm:pb-7">{children}</div>
          {footer ? (
            <footer className="flex flex-col gap-4 border-t bg-muted/70 px-5 py-3 text-meta sm:px-8 sm:py-4">
              {footer}
            </footer>
          ) : null}
        </BusyScope>
      </article>
      {login ? (
        <p className="text-sm font-medium tracking-wide text-white [text-shadow:0_1px_6px_black] lg:hidden">
          {MOTTO}
        </p>
      ) : null}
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
