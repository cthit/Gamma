import * as React from "react";
import { cva, type VariantProps } from "class-variance-authority";
import { Slot } from "radix-ui";

import { useBusy } from "@/lib/busy";
import { cn } from "@/lib/utils";

const buttonVariants = cva(
  "inline-flex shrink-0 cursor-pointer items-center justify-center gap-2 rounded-md text-sm font-semibold whitespace-nowrap transition-[color,background-color,border-color,box-shadow] duration-150 ease-standard select-none focus-visible:outline-2 focus-visible:outline-offset-2 focus-visible:outline-ring disabled:pointer-events-none disabled:opacity-50 aria-invalid:border-destructive [&_svg]:pointer-events-none [&_svg]:shrink-0 [&_svg:not([class*='size-'])]:size-4",
  {
    variants: {
      variant: {
        default:
          "bg-primary text-primary-foreground shadow-card hover:bg-primary-hover active:bg-primary-hover",
        danger:
          "border border-destructive/25 bg-card text-destructive-text hover:border-destructive/50 hover:bg-destructive-soft",
        destructive:
          "bg-destructive text-destructive-foreground shadow-card hover:bg-destructive/90 focus-visible:ring-destructive/30",
        outline:
          "border border-border-strong bg-card text-foreground shadow-card hover:border-input hover:bg-muted",
        secondary:
          "border border-border-strong bg-card text-foreground shadow-card hover:border-input hover:bg-muted",
        ghost: "text-foreground hover:bg-hover",
        link: "h-auto px-0 text-primary-text underline decoration-primary-text/40 underline-offset-4 hover:decoration-primary-text",
      },
      size: {
        default: "h-10 px-4 has-[>svg]:px-3.5",
        // Small buttons are 40px high on touch screens too.
        xs: "h-10 gap-1 px-2.5 text-xs sm:h-7 sm:px-2 has-[>svg]:px-2 [&_svg:not([class*='size-'])]:size-3.5",
        sm: "h-10 gap-1.5 px-3 sm:h-8 has-[>svg]:px-2.5",
        lg: "h-11 px-6 has-[>svg]:px-4",
        icon: "size-10",
        "icon-xs": "size-10 sm:size-7 [&_svg:not([class*='size-'])]:size-3.5",
        "icon-sm": "size-10 sm:size-8",
        "icon-lg": "size-11",
      },
    },
    defaultVariants: {
      variant: "default",
      size: "default",
    },
  },
);

function Button({
  className,
  variant = "default",
  size = "default",
  asChild = false,
  type,
  ...props
}: React.ComponentProps<"button"> &
  VariantProps<typeof buttonVariants> & {
    asChild?: boolean;
  }) {
  const Comp = asChild ? Slot.Root : "button";
  // The fieldset of a busy scope (lib/busy-scope.tsx) disables its buttons while one of its
  // actions runs, but not a link, such as one that cancels: that does nothing meanwhile, before the
  // link itself handles the click.
  const busy = useBusy() && asChild;

  return (
    <Comp
      data-slot="button"
      data-variant={variant}
      data-size={size}
      // Buttons only submit forms when they say so.
      type={asChild ? type : (type ?? "button")}
      className={cn(buttonVariants({ variant, size, className }), busy && "opacity-50")}
      {...props}
      {...(busy
        ? {
            "aria-disabled": true,
            tabIndex: -1,
            onClickCapture: (event: React.MouseEvent) => {
              event.preventDefault();
            },
          }
        : {})}
    />
  );
}

export { Button };
