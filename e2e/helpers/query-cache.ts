import type { Page } from "@playwright/test";

/**
 * What TanStack Query's mutation cache holds on the page: the status of each mutation it keeps,
 * and every string in their requests (variables), answers, errors and contexts, however deep. The
 * page's QueryClient is found the way React DevTools finds components, from the React root's
 * fibers, so no test hook ships in the build.
 */
export async function mutationCache(
  page: Page,
): Promise<{ statuses: string[]; strings: string[] }> {
  return page.evaluate(() => {
    // Typed structurally, the e2e project does not include the DOM library.
    interface Fiber {
      child: Fiber | null;
      sibling: Fiber | null;
      memoizedProps: unknown;
      stateNode: unknown;
    }
    interface Client {
      getMutationCache: () => {
        getAll: () => { state: { status: string } }[];
      };
    }
    const body = (
      globalThis as unknown as {
        document: { body: { children: ArrayLike<Record<string, unknown>> } };
      }
    ).document.body;
    let rootFiber: Fiber | undefined;
    for (const element of Array.from(body.children)) {
      const key = Object.keys(element).find((name) =>
        name.startsWith("__reactContainer$"),
      );
      if (key !== undefined) {
        rootFiber = element[key] as Fiber;
      }
    }
    if (rootFiber === undefined) {
      throw new Error("The page has no React root");
    }
    // The fiber the container holds may be the alternate; its root holds the current one.
    const current = (rootFiber.stateNode as { current: Fiber }).current;
    let client: Client | undefined;
    const fibers: Fiber[] = [current];
    while (client === undefined && fibers.length > 0) {
      const fiber = fibers.pop();
      if (fiber === undefined) {
        break;
      }
      const props = fiber.memoizedProps as { client?: Partial<Client> } | null;
      if (typeof props?.client?.getMutationCache === "function") {
        client = props.client as Client;
      }
      if (fiber.sibling) fibers.push(fiber.sibling);
      if (fiber.child) fibers.push(fiber.child);
    }
    if (client === undefined) {
      throw new Error("The page has no QueryClient");
    }

    const strings: string[] = [];
    const seen = new Set<object>();
    const visit = (value: unknown): void => {
      if (typeof value === "string") {
        strings.push(value);
        return;
      }
      if (typeof value !== "object" || value === null || seen.has(value)) {
        return;
      }
      seen.add(value);
      if (value instanceof Map) {
        for (const [key, entry] of value) {
          visit(key);
          visit(entry);
        }
        return;
      }
      if (value instanceof Error) {
        visit(value.message);
        visit(value.cause);
      }
      for (const entry of Object.values(value)) {
        visit(entry);
      }
    };
    const mutations = client.getMutationCache().getAll();
    for (const mutation of mutations) {
      visit(mutation.state);
    }
    return {
      statuses: mutations.map((mutation) => mutation.state.status),
      strings,
    };
  });
}

/**
 * Every string that TanStack Router keeps of what the loaders of pages returned, however deep: in
 * its cache of pages that were left or preloaded (`_cache`), in the preloads under way, and in the
 * pages shown. The router is found like the QueryClient above, as the `router` of RouterProvider.
 */
export async function routerMatchStrings(page: Page): Promise<string[]> {
  return page.evaluate(() => {
    interface Fiber {
      child: Fiber | null;
      sibling: Fiber | null;
      memoizedProps: unknown;
      stateNode: unknown;
    }
    interface Router {
      _cache: Map<string, unknown>;
      _preloads?: Map<unknown, unknown[]>;
      state: { matches: unknown[] };
    }
    const body = (
      globalThis as unknown as {
        document: { body: { children: ArrayLike<Record<string, unknown>> } };
      }
    ).document.body;
    let rootFiber: Fiber | undefined;
    for (const element of Array.from(body.children)) {
      const key = Object.keys(element).find((name) =>
        name.startsWith("__reactContainer$"),
      );
      if (key !== undefined) {
        rootFiber = element[key] as Fiber;
      }
    }
    if (rootFiber === undefined) {
      throw new Error("The page has no React root");
    }
    const current = (rootFiber.stateNode as { current: Fiber }).current;
    let router: Router | undefined;
    const fibers: Fiber[] = [current];
    while (router === undefined && fibers.length > 0) {
      const fiber = fibers.pop();
      if (fiber === undefined) {
        break;
      }
      const props = fiber.memoizedProps as { router?: Partial<Router> } | null;
      if (props?.router?._cache instanceof Map) {
        router = props.router as Router;
      }
      if (fiber.sibling) fibers.push(fiber.sibling);
      if (fiber.child) fibers.push(fiber.child);
    }
    if (router === undefined) {
      throw new Error("The page has no router with a match cache");
    }

    const strings: string[] = [];
    const seen = new Set<object>();
    const visit = (value: unknown): void => {
      if (typeof value === "string") {
        strings.push(value);
        return;
      }
      if (typeof value !== "object" || value === null || seen.has(value)) {
        return;
      }
      seen.add(value);
      if (value instanceof Map) {
        for (const [key, entry] of value) {
          visit(key);
          visit(entry);
        }
        return;
      }
      for (const entry of Object.values(value)) {
        visit(entry);
      }
    };
    // What the loaders of the pages returned, and their errors. Not their location, which the
    // page shown has in its url anyway, nor their context, which holds the QueryClient.
    const visitMatch = (match: unknown) => {
      if (typeof match !== "object" || match === null) {
        return;
      }
      const { loaderData, error } = match as Record<string, unknown>;
      visit(loaderData);
      visit(error);
    };
    for (const match of router._cache.values()) visitMatch(match);
    for (const matches of router._preloads?.values() ?? []) {
      for (const match of matches) visitMatch(match);
    }
    for (const match of router.state.matches) visitMatch(match);
    return strings;
  });
}

/** Where holdQueryClient keeps the page's QueryClient: set by the test, never by the app. */
const HELD = "__e2eHeldQueryClient";

/**
 * Keeps the page's QueryClient where the test can still read it once the app is gone from the page,
 * such as after the document is left (see heldQueryClient). Found like in mutationCache above.
 */
export async function holdQueryClient(page: Page): Promise<void> {
  await page.evaluate((held) => {
    interface Fiber {
      child: Fiber | null;
      sibling: Fiber | null;
      memoizedProps: unknown;
      stateNode: unknown;
    }
    const browser = globalThis as unknown as Record<string, unknown> & {
      document: { body: { children: ArrayLike<Record<string, unknown>> } };
    };
    let rootFiber: Fiber | undefined;
    for (const element of Array.from(browser.document.body.children)) {
      const key = Object.keys(element).find((name) =>
        name.startsWith("__reactContainer$"),
      );
      if (key !== undefined) {
        rootFiber = element[key] as Fiber;
      }
    }
    if (rootFiber === undefined) {
      throw new Error("The page has no React root");
    }
    const current = (rootFiber.stateNode as { current: Fiber }).current;
    const fibers: Fiber[] = [current];
    while (fibers.length > 0) {
      const fiber = fibers.pop();
      if (fiber === undefined) {
        break;
      }
      const props = fiber.memoizedProps as {
        client?: { getQueryCache?: unknown };
      } | null;
      if (typeof props?.client?.getQueryCache === "function") {
        browser[held] = props.client;
        return;
      }
      if (fiber.sibling) fibers.push(fiber.sibling);
      if (fiber.child) fibers.push(fiber.child);
    }
    throw new Error("The page has no QueryClient");
  }, HELD);
}

/**
 * What the QueryClient that holdQueryClient kept holds: how many queries and mutations, and every
 * string in their state, however deep.
 */
export async function heldQueryClient(
  page: Page,
): Promise<{ queries: number; mutations: number; strings: string[] }> {
  return page.evaluate((held) => {
    interface Client {
      getQueryCache: () => { getAll: () => { state: unknown }[] };
      getMutationCache: () => { getAll: () => { state: unknown }[] };
    }
    const client = (
      globalThis as unknown as Record<string, Client | undefined>
    )[held];
    if (client === undefined) {
      throw new Error("No QueryClient is held");
    }
    const strings: string[] = [];
    const seen = new Set<object>();
    const visit = (value: unknown): void => {
      if (typeof value === "string") {
        strings.push(value);
        return;
      }
      if (typeof value !== "object" || value === null || seen.has(value)) {
        return;
      }
      seen.add(value);
      if (value instanceof Map) {
        for (const [key, entry] of value) {
          visit(key);
          visit(entry);
        }
        return;
      }
      if (value instanceof Error) {
        visit(value.message);
      }
      for (const entry of Object.values(value)) {
        visit(entry);
      }
    };
    const queries = client.getQueryCache().getAll();
    const mutations = client.getMutationCache().getAll();
    for (const query of queries) visit(query.state);
    for (const mutation of mutations) visit(mutation.state);
    return { queries: queries.length, mutations: mutations.length, strings };
  }, HELD);
}

/** Where holdRouter keeps the page's router: set by the test, never by the app. */
const HELD_ROUTER = "__e2eHeldRouter";

/**
 * Keeps the page's router where the test can still read it once the app is gone from the page, such
 * as after the document is left (see heldRouterStrings). Found like in routerMatchStrings above.
 */
export async function holdRouter(page: Page): Promise<void> {
  await page.evaluate((held) => {
    interface Fiber {
      child: Fiber | null;
      sibling: Fiber | null;
      memoizedProps: unknown;
      stateNode: unknown;
    }
    const browser = globalThis as unknown as Record<string, unknown> & {
      document: { body: { children: ArrayLike<Record<string, unknown>> } };
    };
    let rootFiber: Fiber | undefined;
    for (const element of Array.from(browser.document.body.children)) {
      const key = Object.keys(element).find((name) =>
        name.startsWith("__reactContainer$"),
      );
      if (key !== undefined) {
        rootFiber = element[key] as Fiber;
      }
    }
    if (rootFiber === undefined) {
      throw new Error("The page has no React root");
    }
    const current = (rootFiber.stateNode as { current: Fiber }).current;
    const fibers: Fiber[] = [current];
    while (fibers.length > 0) {
      const fiber = fibers.pop();
      if (fiber === undefined) {
        break;
      }
      const props = fiber.memoizedProps as {
        router?: { _cache?: unknown };
      } | null;
      if (props?.router?._cache instanceof Map) {
        browser[held] = props.router;
        return;
      }
      if (fiber.sibling) fibers.push(fiber.sibling);
      if (fiber.child) fibers.push(fiber.child);
    }
    throw new Error("The page has no router");
  }, HELD_ROUTER);
}

/**
 * Every string in the state of the router that holdRouter kept, however deep: its matches, those
 * of the page shown included, with what their loaders returned, their context and errors, its
 * cache of pages that were left or preloaded, and the preloads under way. All but the url of the
 * page shown and the search of its matches, which only hold what the url does: `location`,
 * `resolvedLocation`, `search` and `_strictSearch`.
 */
export async function heldRouterStrings(page: Page): Promise<string[]> {
  return page.evaluate((held) => {
    interface Router {
      _cache: Map<string, unknown>;
      _preloads?: Map<unknown, unknown[]>;
      state: unknown;
    }
    const router = (
      globalThis as unknown as Record<string, Router | undefined>
    )[held];
    if (router === undefined) {
      throw new Error("No router is held");
    }
    const url = new Set([
      "location",
      "resolvedLocation",
      "search",
      "_strictSearch",
    ]);
    const strings: string[] = [];
    const seen = new Set<object>();
    const visit = (value: unknown): void => {
      if (typeof value === "string") {
        strings.push(value);
        return;
      }
      if (typeof value !== "object" || value === null || seen.has(value)) {
        return;
      }
      seen.add(value);
      if (value instanceof Map) {
        for (const [key, entry] of value) {
          visit(key);
          visit(entry);
        }
        return;
      }
      if (value instanceof Error) {
        visit(value.message);
        visit(value.cause);
      }
      for (const [key, entry] of Object.entries(value)) {
        if (!url.has(key)) {
          visit(entry);
        }
      }
    };
    visit(router.state);
    visit(router._cache);
    visit(router._preloads);
    return strings;
  }, HELD_ROUTER);
}
