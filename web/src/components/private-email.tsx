import { Eye, EyeOff } from "lucide-react";
import { useEffect, useState, type ComponentProps } from "react";
import { Button } from "@/components/ui/button";
import { Input } from "@/components/ui/input";
import { cn } from "@/lib/utils";

function useReveal(label = "email") {
  const [shown, setShown] = useState(false);
  useEffect(() => {
    if (!shown) return;
    const hide = () => {
      setShown(false);
    };
    const timer = window.setTimeout(hide, 15_000);
    window.addEventListener("blur", hide);
    document.addEventListener("visibilitychange", hide);
    return () => {
      window.clearTimeout(timer);
      window.removeEventListener("blur", hide);
      document.removeEventListener("visibilitychange", hide);
    };
  }, [shown]);

  return {
    shown,
    privacy: {
      onBlur(event: React.FocusEvent<HTMLSpanElement>) {
        if (!event.currentTarget.contains(event.relatedTarget)) setShown(false);
      },
    },
    toggle: (
      <Button
        variant="ghost"
        size="icon-xs"
        className="text-muted-foreground print:hidden"
        aria-label={shown ? `Hide ${label}` : `Show ${label}`}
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

export function EmailInput({ className, ...props }: ComponentProps<typeof Input>) {
  const { shown, privacy, toggle } = useReveal(
    props.autoComplete === "username" ? "CID or email" : "email",
  );
  return (
    <span {...privacy} className="relative block min-w-0 grow print:hidden">
      <Input
        {...props}
        data-private-email={shown ? undefined : ""}
        className={cn("pr-11", className)}
      />
      <span className="absolute inset-y-0 right-0 flex items-center sm:right-1">{toggle}</span>
    </span>
  );
}
