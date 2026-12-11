import { useEffect, useRef } from "react";
import { cn } from "@/lib/utils";

/**
 * Shows an image the user chose, before it is uploaded. It is drawn on a canvas, so the Content
 * Security Policy needs to allow no blob: or data: images for it.
 */
export function ImagePreview({
  image,
  width,
  height,
  className,
}: {
  image: Blob;
  width: number;
  height: number;
  className?: string;
}) {
  const canvasRef = useRef<HTMLCanvasElement>(null);

  useEffect(() => {
    let cancelled = false;
    let bitmap: ImageBitmap | undefined;
    void createImageBitmap(image)
      .then((loaded) => {
        if (cancelled) {
          // Decoded after the cleanup, which had nothing to close yet.
          loaded.close();
          return;
        }
        bitmap = loaded;
        const element = canvasRef.current;
        const context = element?.getContext("2d");
        if (!element || !context) return;
        // Covers the canvas like object-fit: cover, sharp on high density screens.
        const scale = window.devicePixelRatio || 1;
        element.width = Math.round(width * scale);
        element.height = Math.round(height * scale);
        const fit = Math.max(element.width / loaded.width, element.height / loaded.height);
        const drawnWidth = loaded.width * fit;
        const drawnHeight = loaded.height * fit;
        context.drawImage(
          loaded,
          (element.width - drawnWidth) / 2,
          (element.height - drawnHeight) / 2,
          drawnWidth,
          drawnHeight,
        );
      })
      .catch(() => {
        // Not an image the browser can show; the server decides whether it is one.
      });
    return () => {
      cancelled = true;
      bitmap?.close();
    };
  }, [image, width, height]);

  return (
    <canvas
      ref={canvasRef}
      width={width}
      height={height}
      aria-hidden
      className={cn("block bg-muted", className)}
      style={{ width, height }}
    />
  );
}
