import { useLayoutEffect, type ElementType, type HTMLAttributes, type Ref } from "react";

const LOCKED = "data-scroll-locked";

let locks = 0;

function lock() {
  locks += 1;
  document.documentElement.setAttribute(LOCKED, "");
}

function unlock() {
  locks -= 1;
  if (locks === 0) {
    document.documentElement.removeAttribute(LOCKED);
  }
}

type RemoveScrollProps = HTMLAttributes<HTMLElement> & {
  ref?: Ref<HTMLElement> | undefined;
  as?: ElementType | undefined;
  enabled?: boolean | undefined;
  allowPinchZoom?: boolean | undefined;
  shards?: unknown[] | undefined;
  noIsolation?: boolean | undefined;
  inert?: boolean | undefined;
  removeScrollBar?: boolean | undefined;
  forwardProps?: boolean | undefined;
  noRelative?: boolean | undefined;
  gapMode?: string | undefined;
};

function RemoveScrollComponent({
  as: Component = "div",
  children,
  enabled = true,
  allowPinchZoom: _allowPinchZoom,
  shards: _shards,
  noIsolation: _noIsolation,
  inert: _inert,
  removeScrollBar: _removeScrollBar,
  forwardProps: _forwardProps,
  noRelative: _noRelative,
  gapMode: _gapMode,
  ...props
}: RemoveScrollProps) {
  useLayoutEffect(() => {
    if (!enabled) return;
    lock();
    return unlock;
  }, [enabled]);

  return <Component {...props}>{children}</Component>;
}

RemoveScrollComponent.classNames = {
  fullWidth: "width-before-scroll-bar",
  zeroRight: "right-scroll-bar-position",
};

export { RemoveScrollComponent as RemoveScroll };
