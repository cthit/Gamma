import type { QrCode as QrCodeMessage } from "@/gen/gamma/web/v1/security_pb";

/** A QR code that Gamma drew, as an SVG path of its modules. */
export function QrCode({ code, label }: { code: QrCodeMessage; label: string }) {
  return (
    <svg
      xmlns="http://www.w3.org/2000/svg"
      viewBox={`0 0 ${code.size} ${code.size}`}
      role="img"
      aria-label={label}
      shapeRendering="crispEdges"
      className="aspect-square h-auto w-full max-w-56 rounded-md border"
    >
      <rect width="100%" height="100%" fill="#fff" />
      <path fill="#000" d={code.path} />
    </svg>
  );
}
