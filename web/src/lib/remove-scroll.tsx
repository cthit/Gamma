/**
 * Stands in for the react-remove-scroll package, which Radix's dialogs, menus and popovers use to
 * stop the page from scrolling behind them. That package injects <style> elements, which Gamma's
 * Content Security Policy rightly blocks, since it allows no inline styles at all. This version
 * marks the root element instead, and styles.css stops the page from scrolling while it is marked.
 * With `scrollbar-gutter: stable`, the page keeps the scrollbar's space, so nothing shifts.
 *
 * vite.config.ts points imports of react-remove-scroll here.
 */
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
  // Options of react-remove-scroll that Radix passes and this version has no need for.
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

/** The class names that react-remove-scroll offers for fixed elements; nothing needs them here. */
RemoveScrollComponent.classNames = {
  fullWidth: "width-before-scroll-bar",
  zeroRight: "right-scroll-bar-position",
};

export { RemoveScrollComponent as RemoveScroll };
