import { useEffect, useRef } from "react";
import { cn } from "@/lib/utils";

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
          loaded.close();
          return;
        }
        bitmap = loaded;
        const element = canvasRef.current;
        const context = element?.getContext("2d");
        if (!element || !context) return;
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
      .catch(() => undefined);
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
