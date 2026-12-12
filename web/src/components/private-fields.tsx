import { Eye, EyeOff, X } from "lucide-react";
import { useEffect, useRef, useState, type ComponentProps, type ReactNode } from "react";
import { CopyButton } from "@/components/copyable";
import { QrCode } from "@/components/security/qr-code";
import { Textarea } from "@/components/ui/textarea";
import { Popover, PopoverTrigger, PopoverContent } from "@/components/ui/popover";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/utils";

function useTemporaryReveal(duration: number) {
  const [shown, setShown] = useState(false);

  useEffect(() => {
    if (!shown) return;
    const hide = () => {
      setShown(false);
    };
    const timer = window.setTimeout(hide, duration);
    window.addEventListener("blur", hide);
    document.addEventListener("visibilitychange", hide);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("blur", hide);
      document.removeEventListener("visibilitychange", hide);
    };
  }, [duration, shown]);

  return [shown, setShown] as const;
}

function useReveal(label = "email") {
  const [shown, setShown] = useTemporaryReveal(15_000);
  const controlRef = useRef<HTMLSpanElement>(null);
  const toggleRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!shown) return;
    const onEscape = (event: KeyboardEvent) => {
      if (event.key !== "Escape" || event.isComposing || event.defaultPrevented) return;
      const focused = document.activeElement;
      if (!controlRef.current?.contains(focused)) return;
      event.preventDefault();
      if (!(focused instanceof HTMLInputElement || focused instanceof HTMLTextAreaElement))
        toggleRef.current?.focus({ preventScroll: true });
      setShown(false);
    };
    window.addEventListener("keydown", onEscape, true);
    return () => {
      window.removeEventListener("keydown", onEscape, true);
    };
  }, [shown, setShown]);

  return {
    shown,
    privacy: {
      ref: controlRef,
      onBlur(event: React.FocusEvent<HTMLSpanElement>) {
        if (!event.currentTarget.contains(event.relatedTarget)) setShown(false);
      },
    },
    toggle: (
      <Button
        ref={toggleRef}
        variant="ghost"
        size="icon-sm"
        className="text-muted-foreground hover:text-primary-text print:hidden"
        aria-label={shown ? `Hide ${label}` : `Show ${label}`}
        onMouseDown={(event) => {
          event.preventDefault();
        }}
        onClick={(event) => {
          event.currentTarget.focus({ preventScroll: true });
          setShown(!shown);
        }}
      >
        {shown ? <EyeOff aria-hidden /> : <Eye aria-hidden />}
      </Button>
    ),
  };
}

interface Address {
  email: string;
  mailto?: string | undefined;
  prefix?: string;
}

export function PrivateEmail(props: Address) {
  return <AddressValue key={props.email} {...props} />;
}

function AddressValue({ email, mailto, prefix }: Address) {
  const { shown, privacy, toggle } = useReveal();
  return (
    <span
      {...privacy}
      className="inline-flex max-w-full items-center gap-1 align-middle print:hidden"
    >
      {shown && mailto ? (
        <a className="link min-w-0 break-all" href={mailto}>
          {prefix}
          {email}
        </a>
      ) : (
        <span
          aria-hidden={!shown}
          tabIndex={shown ? -1 : undefined}
          className={cn("min-w-0 break-all", !shown && "blur-sm select-none")}
        >
          {email}
        </span>
      )}
      {toggle}
    </span>
  );
}

export function EmailInput(props: ComponentProps<typeof Input>) {
  return (
    <PrivateInput {...props} label={props.autoComplete === "username" ? "CID or email" : "email"} />
  );
}

export function PasswordInput(props: Omit<ComponentProps<typeof Input>, "type">) {
  const label = props.name?.startsWith("confirm")
    ? "password confirmation"
    : props.name === "currentPassword"
      ? "current password"
      : props.name === "newPassword"
        ? "new password"
        : "password";
  return (
    <PrivateInput
      {...props}
      label={label}
      type="password"
      autoCapitalize="none"
      spellCheck={false}
    />
  );
}

function PrivateInput({
  className,
  label,
  type,
  ...props
}: ComponentProps<typeof Input> & { label: string }) {
  const { shown, privacy, toggle } = useReveal(label);
  return (
    <span
      {...privacy}
      className={cn(
        "relative block min-w-0 grow print:hidden",
        props.autoComplete === "one-time-code" && "max-w-52",
      )}
    >
      <Input
        {...props}
        type={type === "password" && shown ? "text" : type}
        data-private-input={type === "password" || shown ? undefined : ""}
        className={cn("pr-12", className)}
      />
      <span className="absolute inset-y-0 right-0 flex items-center sm:right-1">{toggle}</span>
    </span>
  );
}

interface Secret {
  label:
    | "recovery key"
    | "authenticator app key"
    | "recovery link"
    | "client secret"
    | "API key"
    | "authorization header";
  value: string;
}

function RevealSecret({
  label,
  children,
}: {
  label: Secret["label"] | "QR code";
  children: ReactNode;
}) {
  const [shown, setShown] = useTemporaryReveal(60_000);
  const action = shown ? "Hide" : "Show";
  return (
    <Popover open={shown} onOpenChange={setShown}>
      <PopoverTrigger asChild>
        <Button
          size="sm"
          variant="ghost"
          aria-label={action + " " + label}
          className="text-primary-text print:hidden"
        >
          {shown ? <EyeOff aria-hidden /> : <Eye aria-hidden />}
          {label === "QR code" ? action + " QR code" : action}
        </Button>
      </PopoverTrigger>
      <PopoverContent
        aria-label={label}
        align="start"
        side="top"
        collisionPadding={12}
        className="max-h-(--radix-popover-content-available-height) w-fit max-w-[min(26rem,var(--radix-popover-content-available-width,calc(100vw-1.5rem)))] overflow-auto p-3 print:hidden"
      >
        <div className="mb-1 flex items-center justify-between gap-4">
          <span className="text-sm font-semibold first-letter:uppercase">{label}</span>
          <Button
            size="icon-sm"
            variant="ghost"
            aria-label="Close"
            onClick={() => {
              setShown(false);
            }}
          >
            <X aria-hidden />
          </Button>
        </div>
        {shown && children}
      </PopoverContent>
    </Popover>
  );
}

export function PrivateCode({ value, label }: Secret) {
  return (
    <span
      key={value}
      role="group"
      aria-label={label}
      className="flex min-w-0 flex-wrap items-center gap-1 print:hidden"
    >
      <RevealSecret label={label}>
        <code
          className={cn(
            "block rounded-md bg-muted px-3 py-2 font-mono text-sm wrap-anywhere select-all",
            label === "recovery key" && "text-lg leading-relaxed [word-spacing:0.25em]",
          )}
        >
          {value}
        </code>
      </RevealSecret>
      <CopyButton value={value} label={label} />
    </span>
  );
}

export function AuthenticatorQrCode({ code }: Pick<ComponentProps<typeof QrCode>, "code">) {
  return (
    <RevealSecret key={code.path} label="QR code">
      <div className="w-56 max-w-full">
        <QrCode code={code} label="QR code for setting up your authenticator app" />
      </div>
    </RevealSecret>
  );
}

export function OneTimeCodeInput(
  props: Pick<
    ComponentProps<typeof Input>,
    "id" | "value" | "defaultValue" | "onChange" | "ref" | "aria-invalid" | "aria-describedby"
  >,
) {
  return (
    <PrivateInput
      {...props}
      label="code"
      name="code"
      type="text"
      inputMode="numeric"
      autoComplete="one-time-code"
      pattern="[0-9 ]*"
      maxLength={7}
      required
      className="h-12 font-mono text-xl tracking-[0.2em] sm:text-xl"
    />
  );
}

export function RecoveryKeyInput(props: ComponentProps<typeof Textarea>) {
  const { shown, privacy, toggle } = useReveal("recovery key");
  return (
    <span {...privacy} className="relative block min-w-0 print:hidden">
      <Textarea
        {...props}
        name="recoveryKey"
        rows={4}
        autoComplete="off"
        autoCapitalize="characters"
        spellCheck={false}
        required
        data-private-input={shown ? undefined : ""}
        className="field-sizing-fixed min-h-28 pr-12 font-mono uppercase"
      />
      <span className="absolute top-1 right-1">{toggle}</span>
    </span>
  );
}
