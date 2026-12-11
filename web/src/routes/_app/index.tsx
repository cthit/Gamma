import { MeService } from "@/gen/gamma/web/v1/me_pb";
import { createFileRoute } from "@tanstack/react-router";
import { Home } from "@/components/me/home";
import { ensureQuery } from "@/lib/query";

export const Route = createFileRoute("/_app/")({
  loader: ({ context, ...load }) =>
    ensureQuery(context.queryClient, load, MeService.method.getMe, {}),
  component: Home,
});
