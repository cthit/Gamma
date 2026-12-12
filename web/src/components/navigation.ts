import {
  AppWindow,
  Building2,
  ClipboardCheck,
  Gauge,
  House,
  KeySquare,
  LayoutGrid,
  ListChecks,
  ShieldCheck,
  ShieldUser,
  Tags,
  Ticket,
  Trash2,
  UserRound,
  Users,
  type LucideIcon,
  Contact,
  BadgeCheck,
} from "lucide-react";

export interface NavItem {
  to: string;
  label: string;
  icon: LucideIcon;
  aliases: string[];
  also?: string[];
  exact?: boolean;
}

export const directoryLinks: NavItem[] = [
  {
    to: "/",
    aliases: ["start", "me", "my page", "profile"],
    label: "Home",
    icon: House,
    exact: true,
  },
  {
    to: "/users",
    aliases: ["users", "directory", "members", "students", "classmates", "people"],
    label: "People",
    icon: Users,
  },
  {
    to: "/groups",
    aliases: ["committees", "super groups", "board", "societies", "yearbooks", "alumni"],
    label: "Groups",
    icon: LayoutGrid,
    also: ["/super-groups"],
  },
];

export const accountLinks: NavItem[] = [
  {
    to: "/me/accepted-clients",
    aliases: ["apps", "oauth", "signed in"],
    label: "Your accepted clients",
    icon: BadgeCheck,
  },
  {
    to: "/my-clients",
    aliases: ["apps", "developer", "oauth"],
    label: "Your clients",
    icon: AppWindow,
  },
  {
    to: "/me/security",
    aliases: ["password", "passkey", "two factor", "2fa", "authenticator", "recovery key"],
    label: "Sign in and security",
    icon: ShieldCheck,
  },
];

export const adminLinks: NavItem[] = [
  { to: "/posts", aliases: ["roles", "titles"], label: "Posts", icon: Contact },
  { to: "/types", aliases: ["super group types"], label: "Types", icon: Tags },
  { to: "/clients", aliases: ["oauth", "apps"], label: "Official clients", icon: Building2 },
  { to: "/user-clients", aliases: ["oauth", "apps"], label: "User clients", icon: UserRound },
  { to: "/api-keys", aliases: ["token", "api"], label: "Api keys", icon: KeySquare },
  {
    to: "/activation-codes",
    aliases: ["register", "signup"],
    label: "Activation codes",
    icon: Ticket,
  },
  { to: "/admins", aliases: ["administrators"], label: "Admins", icon: ShieldUser },
  { to: "/gdpr", aliases: ["gdpr"], label: "Gdpr trained", icon: ClipboardCheck },
  {
    to: "/data-deletion",
    aliases: ["gdpr", "delete", "requests"],
    label: "Data deletion",
    icon: Trash2,
  },
  { to: "/allow-list", aliases: ["cid", "register"], label: "Allow lists", icon: ListChecks },
  { to: "/throttling", aliases: ["rate limit", "blocked"], label: "Throttling", icon: Gauge },
];
