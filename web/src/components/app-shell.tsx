import { Link, useRouterState } from "@tanstack/react-router";
import {
  AppWindow,
  Building2,
  ClipboardCheck,
  Gauge,
  House,
  KeySquare,
  LayoutGrid,
  ListChecks,
  LogOut,
  Menu,
  ShieldCheck,
  ShieldUser,
  Tags,
  Ticket,
  Trash2,
  TriangleAlert,
  UserRound,
  Users,
  type LucideIcon,
  ExternalLink,
  Contact,
  BadgeCheck,
} from "lucide-react";
import { useId, useState, type ReactNode } from "react";
import { SearchButton } from "@/components/search";
import { Button } from "@/components/ui/button";
import { Sheet, SheetContent, SheetDescription, SheetTitle } from "@/components/ui/sheet";
import { userAvatarUrl } from "@/lib/images";
import { LogoutForm } from "@/lib/forms";
import { useSession } from "@/lib/session";
import { cn } from "@/lib/utils";

interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  also?: string[];
  exact?: boolean;
}

const memberLinks: NavItem[] = [
  { to: "/", label: "Home", icon: House, exact: true },
  { to: "/groups", label: "Groups", icon: LayoutGrid, also: ["/super-groups"] },
  { to: "/users", label: "People", icon: Users },
  { to: "/me/accepted-clients", label: "Your accepted clients", icon: BadgeCheck },
  { to: "/my-clients", label: "Your clients", icon: AppWindow },
  { to: "/me/security", label: "Sign in and security", icon: ShieldCheck },
];

const adminLinks: NavItem[] = [
  { to: "/posts", label: "Posts", icon: Contact },
  { to: "/types", label: "Types", icon: Tags },
  { to: "/clients", label: "Official clients", icon: Building2 },
  { to: "/user-clients", label: "User clients", icon: UserRound },
  { to: "/api-keys", label: "Api keys", icon: KeySquare },
  { to: "/activation-codes", label: "Activation codes", icon: Ticket },
  { to: "/admins", label: "Admins", icon: ShieldUser },
  { to: "/gdpr", label: "Gdpr trained", icon: ClipboardCheck },
  { to: "/data-deletion", label: "Data deletion", icon: Trash2 },
  { to: "/allow-list", label: "Allow lists", icon: ListChecks },
  { to: "/throttling", label: "Throttling", icon: Gauge },
];

/** The signed in layout: a fixed header, the navigation beside the page, and the page. */
export function AppShell({ children }: { children: ReactNode }) {
  const [navOpen, setNavOpen] = useState(false);
  // The navigation is in the page beside it on wide screens, and in the menu on narrow ones.
  const menuNavId = useId();

  return (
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
        <aside className="hidden border-r bg-nav lg:block">
          <div className="sticky top-header h-[calc(100dvh-var(--spacing-header))] overflow-y-auto">
            <Navigation />
          </div>
        </aside>
        <Sheet open={navOpen} onOpenChange={setNavOpen}>
          <SheetContent
            side="left"
            className="w-[min(20rem,85vw)] gap-0 overflow-y-auto bg-nav p-0 pt-12"
          >
            <SheetTitle className="sr-only">Menu</SheetTitle>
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
            className="mx-auto flex w-full max-w-content flex-col gap-6 px-4 pt-6 pb-16 outline-none sm:px-6 lg:px-8 lg:pt-8"
          >
            {children}
          </main>
        </div>
      </div>
    </div>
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
    <header className="sticky top-0 z-40 flex h-header items-center gap-2 border-b bg-card/95 px-3 backdrop-blur supports-[backdrop-filter]:bg-card/85 sm:gap-4 sm:px-6 lg:grid lg:grid-cols-[calc(var(--spacing-nav)-1.5rem)_minmax(0,1fr)_auto] lg:gap-0 lg:pr-8 lg:pl-5">
      <Button
        variant="secondary"
        size="icon"
        className="lg:hidden"
        aria-expanded={navOpen}
        aria-controls={menuNavId}
        onClick={onOpenNav}
      >
        <Menu aria-hidden />
        <span className="sr-only">Menu</span>
      </Button>
      <Link to="/" className="flex shrink-0 items-center gap-2.5 rounded-md">
        <img src="/img/itlogo.svg" alt="" width={32} height={32} className="size-8" />
        <h1 className="hidden font-mono text-lg leading-none font-extrabold tracking-tight sm:block">
          Gamma
        </h1>
      </Link>
      <div className="min-w-0 grow lg:max-w-xl lg:pl-3">{user ? <SearchButton /> : null}</div>
      {user ? (
        <div className="flex shrink-0 items-center gap-2 sm:gap-3">
          <Link to="/" className="flex items-center gap-2 rounded-md">
            <img
              src={userAvatarUrl(user.id, user.avatarVersion)}
              alt=""
              width={32}
              height={32}
              className="size-8 rounded-full bg-muted object-cover"
            />
            <span className="sr-only text-sm font-medium md:not-sr-only">Hey, {user.nick}!</span>
          </Link>
          <LogoutForm>
            <Button type="submit" variant="secondary" className="max-sm:size-10 max-sm:px-0">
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
    <nav id={id} aria-label="Main" className="flex flex-col gap-6 px-3 py-4 lg:py-6">
      <ul className="flex flex-col gap-0.5">
        {memberLinks.map((item) => (
          <NavLink key={item.to} item={item} onNavigate={onNavigate} />
        ))}
      </ul>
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
      <div className="flex flex-col gap-2 border-t px-3 pt-6 text-meta text-muted-foreground">
        <Link to="/user-agreement" onClick={onNavigate} className="hover:text-foreground">
          User agreement
        </Link>
        <a
          href="https://github.com/cthit/gamma"
          target="_blank"
          rel="noopener noreferrer"
          className="inline-flex items-center gap-1.5 hover:text-foreground"
        >
          GitHub
          <ExternalLink aria-hidden className="size-3.5" />
          <span className="sr-only">(opens in a new tab)</span>
        </a>
        <p>
          Made by{" "}
          <a href="https://digit.chalmers.it" className="link">
            digIT
          </a>
        </p>
        <img src="/img/digit18.svg" alt="digit18 smurf" width={96} height={110} className="mt-2" />
      </div>
    </nav>
  );
}

function NavLink({ item, onNavigate }: { item: NavItem; onNavigate?: (() => void) | undefined }) {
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
          "relative flex min-h-10 items-center gap-3 rounded-md px-3 py-2 text-sm font-medium text-foreground/80 transition-colors duration-150 hover:bg-hover hover:text-foreground lg:min-h-9",
          active &&
            "bg-nav-active text-primary-text shadow-card before:absolute before:inset-y-2 before:left-0 before:w-[3px] before:rounded-full before:bg-primary hover:bg-nav-active hover:text-primary-text",
        )}
        activeProps={{}}
      >
        <item.icon aria-hidden className="size-4 shrink-0" />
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
  return (
    <section
      aria-labelledby="action-required-title"
      className="flex gap-3 border-b border-destructive/30 bg-destructive-soft px-4 py-4 text-destructive-text sm:px-6"
    >
      <TriangleAlert aria-hidden className="mt-1 size-5 shrink-0" />
      <div className="flex flex-col gap-2">
        <h2 id="action-required-title" className="font-bold">
          Action required
        </h2>
        {required.overdue > 0 ? (
          <p>
            {required.overdue} data deletion{" "}
            {required.overdue === 1 ? "request is" : "requests are"} past the one month deadline.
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
        <div>
          <Button asChild variant="destructive">
            <Link to="/data-deletion">Go to data deletion requests</Link>
          </Button>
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
