import { DirectoryImages, PersonAvatar } from "@/components/directory-images";
import { Link, useRouterState } from "@tanstack/react-router";
import { ArrowRight, ExternalLink, LogOut, Menu, TriangleAlert } from "lucide-react";
import { directoryLinks, accountLinks, adminLinks, type NavItem } from "@/components/navigation";
import { MOTTO } from "@/lib/brand";
import { useId, useState, type ReactNode } from "react";
import { SearchButton } from "@/components/search";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetTitle } from "@/components/ui/sheet";
import { LogoutForm } from "@/lib/forms";
import { useSession } from "@/lib/session";
import { cn } from "@/lib/utils";

/** The signed in layout: a fixed header, the navigation beside the page, and the page. */
export function AppShell({ children }: { children: ReactNode }) {
  const [navOpen, setNavOpen] = useState(false);
  // The navigation is in the page beside it on wide screens, and in the menu on narrow ones.
  const menuNavId = useId();

  return (
    <DirectoryImages>
      <div className="min-h-dvh">
        <a
          href="#main"
          className="sr-only z-[70] rounded-md bg-card px-4 py-2 font-semibold shadow-overlay focus:not-sr-only focus:fixed focus:top-3 focus:left-3"
        >
          Skip to main content
        </a>
        <NavigationProgress />
        <Header
          onOpenNav={() => {
            setNavOpen(true);
          }}
          navOpen={navOpen}
          menuNavId={menuNavId}
        />
        <div className="lg:grid lg:grid-cols-[var(--spacing-nav)_minmax(0,1fr)]">
          <nav aria-label="Directory" className="border-b bg-nav px-3 py-1.5 lg:hidden">
            <ul className="mx-auto grid max-w-lg grid-cols-3 gap-1">
              {directoryLinks.map((item) => (
                <NavLink key={item.to} item={item} compact />
              ))}
            </ul>
          </nav>
          <aside className="hidden min-h-[calc(100dvh-var(--spacing-header))] border-r bg-nav lg:block">
            <div className="sticky top-header h-[calc(100dvh-var(--spacing-header))] overflow-y-auto overscroll-contain [scrollbar-width:thin]">
              <Navigation />
            </div>
          </aside>
          <Sheet open={navOpen} onOpenChange={setNavOpen}>
            <SheetContent
              side="left"
              className="w-[min(21rem,89vw)] gap-0 overflow-y-auto overscroll-contain bg-nav p-0"
            >
              <SheetTitle className="flex min-h-14 items-center border-b px-6 text-heading">
                Menu
              </SheetTitle>
              <SheetDescription className="sr-only">Pages of Gamma</SheetDescription>
              <Navigation
                id={menuNavId}
                onNavigate={() => {
                  setNavOpen(false);
                }}
              />
            </SheetContent>
          </Sheet>
          <div className="min-w-0">
            <ActionRequired />
            <main
              id="main"
              tabIndex={-1}
              className="mx-auto flex w-full min-w-0 max-w-content flex-col gap-6 px-4 pt-5 pb-12 outline-none sm:px-6 sm:pt-7 lg:px-8 lg:pt-8 xl:px-10"
            >
              {children}
            </main>
          </div>
        </div>
      </div>
    </DirectoryImages>
  );
}

function Header({
  onOpenNav,
  navOpen,
  menuNavId,
}: {
  onOpenNav: () => void;
  navOpen: boolean;
  /** The id of the navigation in the menu that the button opens. */
  menuNavId: string;
}) {
  const { user } = useSession();
  return (
    <header className="sticky top-0 z-40 flex h-header items-center gap-2 border-b bg-nav px-3 sm:gap-4 sm:px-6 lg:grid lg:grid-cols-[calc(var(--spacing-nav)-1.5rem)_minmax(0,1fr)_auto] lg:pr-8">
      <Button
        variant="ghost"
        size="icon"
        className="lg:hidden"
        aria-expanded={navOpen}
        aria-controls={menuNavId}
        onClick={onOpenNav}
      >
        <Menu aria-hidden />
        <span className="sr-only">Menu</span>
      </Button>
      <Link to="/" className="flex w-fit shrink-0 items-center gap-2.5 rounded-md">
        <img src="/img/itlogo.svg" alt="" width={36} height={36} className="size-8 sm:size-9" />
        <h1 className="sr-only font-mono text-[1.375rem] leading-none font-extrabold tracking-tight sm:not-sr-only">
          Gamma
        </h1>
      </Link>
      <div className="min-w-0 grow lg:max-w-xl lg:pl-4 xl:pl-6">
        {user ? <SearchButton /> : null}
      </div>
      {user ? (
        <div className="flex min-w-0 shrink-0 items-center gap-1 sm:gap-4">
          <Link
            to="/"
            className="flex min-w-0 items-center gap-2.5 rounded-md hover:text-primary-text"
          >
            <PersonAvatar id={user.id} version={user.avatarVersion} name={user.nick} size={32} />
            <span className="sr-only max-w-48 truncate text-sm font-semibold md:not-sr-only">
              Hey, {user.nick}!
            </span>
          </Link>
          <LogoutForm>
            <Button
              type="submit"
              variant="ghost"
              className="text-muted-foreground hover:text-foreground max-sm:size-10 max-sm:px-0"
            >
              <LogOut aria-hidden />
              <span className="sr-only sm:not-sr-only">Logout</span>
            </Button>
          </LogoutForm>
        </div>
      ) : null}
    </header>
  );
}

function Navigation({
  id,
  onNavigate,
}: {
  id?: string | undefined;
  onNavigate?: (() => void) | undefined;
}) {
  const { user } = useSession();
  const adminHeadingId = useId();
  return (
    <nav id={id} aria-label="Main" className="flex min-h-full flex-col gap-5 px-3 py-4 lg:py-5">
      <ul className="flex flex-col gap-0.5">
        {directoryLinks.map((item) => (
          <NavLink key={item.to} item={item} onNavigate={onNavigate} />
        ))}
      </ul>
      <div className="flex flex-col gap-1">
        <h2 className="px-3 text-eyebrow text-muted-foreground uppercase">Account</h2>
        <ul className="flex flex-col gap-0.5">
          {accountLinks.map((item) => (
            <NavLink key={item.to} item={item} onNavigate={onNavigate} />
          ))}
        </ul>
      </div>
      {user?.admin ? (
        <div className="flex flex-col gap-1">
          <h2 id={adminHeadingId} className="px-3 text-eyebrow text-muted-foreground uppercase">
            Admin
          </h2>
          <ul aria-labelledby={adminHeadingId} className="flex flex-col gap-0.5">
            {adminLinks.map((item) => (
              <NavLink key={item.to} item={item} onNavigate={onNavigate} />
            ))}
          </ul>
        </div>
      ) : null}
      <div className="mt-auto flex flex-wrap items-center gap-x-4 gap-y-2 border-t px-3 pt-4 text-meta text-muted-foreground">
        <Link
          to="/user-agreement"
          onClick={onNavigate}
          className="inline-flex min-h-6 items-center hover:text-foreground"
        >
          User agreement
        </Link>
        <a
          href="https://github.com/cthit/gamma"
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex min-h-6 items-center gap-1 hover:text-foreground"
        >
          GitHub
          <ExternalLink aria-hidden className="size-3.5" />
          <span className="sr-only">(opens in a new tab)</span>
        </a>
        <div className="flex w-full items-center gap-2">
          <img src="/img/digit18.svg" alt="digit18 smurf" loading="lazy" width={32} height={37} />
          <div>
            <p>
              Made by{" "}
              <a href="https://digit.chalmers.it" className="link">
                digIT
              </a>
            </p>
            <p className="text-[0.71875rem] font-medium">{MOTTO}</p>
          </div>
        </div>
      </div>
    </nav>
  );
}

function NavLink({
  item,
  onNavigate,
  compact,
}: {
  item: NavItem;
  onNavigate?: (() => void) | undefined;
  compact?: boolean;
}) {
  const pathname = useRouterState({ select: (state) => state.location.pathname });
  const active = item.exact
    ? pathname === item.to
    : [item.to, ...(item.also ?? [])].some(
        (prefix) => pathname === prefix || pathname.startsWith(`${prefix}/`),
      );
  return (
    <li>
      <Link
        to={item.to}
        onClick={onNavigate}
        aria-current={active ? "page" : undefined}
        className={cn(
          "relative flex min-h-11 items-center gap-3 rounded-md px-3 py-2 text-sm font-medium text-muted-foreground transition-colors duration-150 hover:bg-hover hover:text-foreground lg:min-h-9",
          compact && "min-h-10 justify-center gap-1.5 px-1",
          active &&
            "bg-nav-active font-semibold text-primary-text hover:bg-nav-active hover:text-primary-text",
        )}
        activeProps={{}}
      >
        <item.icon
          aria-hidden
          className="size-[1.125rem] shrink-0"
          strokeWidth={active ? 2 : 1.8}
        />
        {item.label}
      </Link>
    </li>
  );
}

/** Tells admins when data deletion requests need attention. */
function ActionRequired() {
  const required = useSession().dataDeletionActionRequired;
  if (!required) {
    return null;
  }
  const overdue = required.overdue > 0;
  return (
    <section
      aria-labelledby="action-required-title"
      className={cn(
        "border-b",
        overdue
          ? "border-destructive/25 bg-destructive-soft text-destructive-text"
          : "border-warning-text/20 bg-warning-soft text-warning-text",
      )}
    >
      <div className="mx-auto flex max-w-content items-start gap-2.5 px-4 py-2.5 text-meta sm:items-center sm:px-6 lg:px-8 xl:px-10">
        <TriangleAlert aria-hidden className="mt-0.5 size-4 shrink-0 sm:mt-0" />
        <div className="flex min-w-0 grow flex-col items-start gap-x-4 gap-y-1 sm:flex-row sm:items-center">
          <div className="flex grow flex-wrap items-baseline gap-x-2">
            <h2 id="action-required-title" className="font-bold">
              Action required
            </h2>
            {overdue ? (
              <p>
                {required.overdue} data deletion{" "}
                {required.overdue === 1 ? "request is" : "requests are"} past the one month
                deadline.
              </p>
            ) : null}
            {required.noRecipients ? (
              <p>
                No one gets the daily email about data deletion requests.
                {required.open > 0
                  ? ` There ${required.open === 1 ? "is 1 open request" : `are ${required.open} open requests`}.`
                  : null}
              </p>
            ) : null}
          </div>
          <Link
            to="/data-deletion"
            className="inline-flex min-h-6 shrink-0 items-center gap-1 rounded-xs font-semibold underline underline-offset-4"
          >
            Go to data deletion requests
            <ArrowRight aria-hidden className="size-3.5" />
          </Link>
        </div>
      </div>
    </section>
  );
}

/** A thin bar at the top while a page takes long to load. It never moves the page. */
function NavigationProgress() {
  const loading = useRouterState({ select: (state) => state.status === "pending" });
  return (
    <div
      aria-hidden
      className={cn(
        "pointer-events-none fixed inset-x-0 top-0 z-50 h-0.5 origin-left bg-primary transition-transform duration-500",
        loading ? "scale-x-75 delay-300" : "scale-x-0 duration-0",
      )}
    />
  );
}
