import { Eye, EyeOff } from "lucide-react";
import { useEffect, useRef, useState, type ComponentProps } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/utils";

function useReveal(label = "email") {
  const [shown, setShown] = useState(false);
  const controlRef = useRef<HTMLSpanElement>(null);
  const toggleRef = useRef<HTMLButtonElement>(null);

  useEffect(() => {
    if (!shown) return;
    const hide = () => {
      setShown(false);
    };
    const onEscape = (event: KeyboardEvent) => {
      if (event.key !== "Escape" || event.isComposing || event.defaultPrevented) return;
      const focused = document.activeElement;
      if (!controlRef.current?.contains(focused)) return;
      event.preventDefault();
      if (!(focused instanceof HTMLInputElement)) toggleRef.current?.focus({ preventScroll: true });
      hide();
    };
    const timer = window.setTimeout(hide, 15_000);
    window.addEventListener("keydown", onEscape, true);
    window.addEventListener("blur", hide);
    document.addEventListener("visibilitychange", hide);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("keydown", onEscape, true);
      window.removeEventListener("blur", hide);
      document.removeEventListener("visibilitychange", hide);
    };
  }, [shown]);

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
    <span {...privacy} className="relative block min-w-0 grow print:hidden">
      <Input
        {...props}
        type={type === "password" && shown ? "text" : type}
        data-private-email={type === "password" || shown ? undefined : ""}
        className={cn("pr-11", className)}
      />
      <span className="absolute inset-y-0 right-0 flex items-center sm:right-1">{toggle}</span>
    </span>
  );
}
