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
  // Tells the failure of every change that no form or card on the page shows (see failures.ts).
  mutationCache: createMutationCache(),
  defaultOptions: {
    queries: {
      // Pages load their data before they render, so data is fresh when a page opens. Keep it a
      // little while, so going back and forth between pages is instant.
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
  // Pages start loading when the pointer rests on a link, and only render once their data is
  // there, so nothing jumps around while a page loads.
  defaultPreload: "intent",
  defaultPreloadStaleTime: 0,
  defaultPendingMs: 600,
  defaultPendingMinMs: 0,
  scrollRestoration: true,
  // A page opened for another id, such as going from one post to another with search, starts
  // over: nothing typed into the form of the one is left for the other, nor anything shown once,
  // such as a recovery link.
  defaultRemountDeps: ({ params }) => params,
});

declare module "@tanstack/react-router" {
  interface Register {
    router: typeof router;
  }
}

// A call's answer, or an action's, leads the user elsewhere only while they are still where it was
// made: in the same navigation, which going back to the page is not.
watchNavigations(router.history);
bindCallsTo(router);

const root = document.getElementById("root");
if (!root) {
  throw new Error("The page has no #root element");
}

const reactRoot = createRoot(root, {
  // React logs every error that the error boundary of a page catches. Those that the page shows as
  // a state of its own, such as "not found", are no error of the app: only report the others.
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

// Nothing of the app lives on in a document that the browser keeps (see lib/document-left.ts):
// the page is taken off the screen, and what the caches hold is forgotten, mutations included.
onDocumentLeft(() => {
  reactRoot.unmount();
  queryClient.clear();
  router.clearCache();
});
