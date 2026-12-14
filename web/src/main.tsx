import { TransportProvider } from "@connectrpc/connect-query";
import { QueryClient, QueryClientProvider } from "@tanstack/react-query";
import { createRouter, RouterProvider } from "@tanstack/react-router";
import { StrictMode } from "react";
import { createRoot } from "react-dom/client";
import { TooltipProvider } from "@/components/ui/tooltip";
import { onDocumentLeft } from "@/lib/document-left";
import { createMutationCache } from "@/lib/failures";
import { watchNavigations } from "@/lib/navigation";
import { bindCallsTo, isExpectedError, transport } from "@/lib/rpc";
import { trackSession } from "@/lib/session";
import { routeTree } from "@/routeTree.gen";
import "@/styles.css";

const queryClient = new QueryClient({
  mutationCache: createMutationCache(),
  defaultOptions: {
    queries: {
      staleTime: 30_000,
      retry: (failureCount, error) =>
        failureCount < 1 && !(error instanceof Error && "code" in error),
    },
  },
});
trackSession(queryClient);

const router = createRouter({
  routeTree,
  context: { queryClient },
  defaultPreload: "intent",
  defaultPreloadStaleTime: 0,
  defaultPendingMs: 600,
  defaultPendingMinMs: 0,
  scrollRestoration: true,
  defaultRemountDeps: ({ params }) => params,
});

declare module "@tanstack/react-router" {
  interface Register {
    router: typeof router;
  }
}

watchNavigations(router.history);
bindCallsTo(router);

const root = document.getElementById("root");
if (!root) {
  throw new Error("The page has no #root element");
}

const reactRoot = createRoot(root, {
  onCaughtError: (error) => {
    if (!isExpectedError(error)) {
      reportError(error);
    }
  },
});
reactRoot.render(
  <StrictMode>
    <TransportProvider transport={transport}>
      <QueryClientProvider client={queryClient}>
        <TooltipProvider>
          <RouterProvider router={router} />
        </TooltipProvider>
      </QueryClientProvider>
    </TransportProvider>
  </StrictMode>,
);

onDocumentLeft(() => {
  reactRoot.unmount();
  queryClient.clear();
  router.clearCache();
});
