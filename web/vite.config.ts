import { readFile } from "node:fs/promises";
import { request as httpRequest, type ClientRequest, type IncomingMessage } from "node:http";
import { request as httpsRequest } from "node:https";
import { fileURLToPath, URL } from "node:url";
import babel from "@rolldown/plugin-babel";
import tailwindcss from "@tailwindcss/vite";
import { tanstackRouter } from "@tanstack/router-plugin/vite";
import react, { reactCompilerPreset } from "@vitejs/plugin-react";
import { defineConfig, type Plugin } from "vite";

const backend = process.env["GAMMA_URL"] ?? "http://localhost:8081";

/** Paths that are the frontend's own files, which Vite serves. Everything else is Gamma's. */
const viteFiles = /^\/(@|src\/|node_modules\/|assets\/|img\/|fonts\/)/;

/**
 * Marks Gamma's answers that are its page of the web interface (SpaShell.SHELL_HEADER), with the
 * value "page".
 */
const shellHeader = "x-gamma-shell";

/**
 * Page loads (GETs that accept HTML, other than the frontend's own files) go to Gamma, like in
 * production, so that everything Gamma does for a page load happens in development too: the web
 * security filter chain decides who may open the page and sends the browser to sign-in steps, and
 * the page controllers do what they do before a page is shown, such as mailing the email code.
 *
 * Gamma's answer comes back as it is, unless it is Gamma's page of the web interface, which only
 * SpaShell answers with and marks with its header set to "page". That page is Vite's index.html
 * instead, with hot reloading, with Gamma's status and headers, and the error meta tags of an error
 * page. The Content Security Policy is left out, as Vite's hot reloading runs inline scripts.
 * Anything else, such as Spring Security's own pages and the controllers' redirects, comes back
 * untouched.
 *
 * Only paths go to Gamma, to the protocol, host and port of GAMMA_URL: a request target that isn't
 * a path, such as `//example.com/` or `http://example.com/`, is refused, so that no request can
 * send the browser's headers and cookies anywhere else.
 */
function gammaPageLoads(): Plugin {
  return {
    name: "gamma-page-loads",
    configureServer(server) {
      const target = new URL(backend);
      const send = target.protocol === "https:" ? httpsRequest : httpRequest;
      server.middlewares.use((request, response, next) => {
        const path = request.url ?? "";
        // Origin form only: a path, and not one that a URL would read as another host.
        if (!path.startsWith("/") || path.startsWith("//")) {
          response.writeHead(400, { "content-type": "text/plain; charset=utf-8" });
          response.end("Bad request");
          return;
        }
        const accept = request.headers.accept ?? "";
        if (request.method !== "GET" || !accept.includes("text/html") || viteFiles.test(path)) {
          next();
          return;
        }
        const headers = { ...request.headers };
        // Uncompressed, so that Gamma's page can be read.
        delete headers["accept-encoding"];
        let forwarded: ClientRequest;
        try {
          forwarded = send(
            {
              protocol: target.protocol,
              hostname: target.hostname,
              port: target.port,
              path,
              method: "GET",
              headers,
            },
            (gamma: IncomingMessage) => {
              const status = gamma.statusCode ?? 502;
              if (gamma.headers[shellHeader] !== "page") {
                response.writeHead(status, gamma.headers);
                gamma.pipe(response);
                return;
              }
              const chunks: Buffer[] = [];
              gamma.on("data", (chunk: Buffer) => chunks.push(chunk));
              gamma.on("error", next);
              gamma.on("end", () => {
                void (async () => {
                  const page = Buffer.concat(chunks).toString("utf8");
                  const errorTags = page.match(/<meta name="gamma-error-[^>]*>/g) ?? [];
                  const index = await readFile(new URL("./index.html", import.meta.url), "utf8");
                  // A function, so that `$&` and the like in the tags are not replacement patterns.
                  const html = (await server.transformIndexHtml(path, index)).replace(
                    "</head>",
                    () => `${errorTags.join("")}</head>`,
                  );
                  const answer = { ...gamma.headers };
                  delete answer["content-length"];
                  delete answer["content-security-policy"];
                  delete answer["transfer-encoding"];
                  response.writeHead(status, answer);
                  response.end(html);
                })().catch(next);
              });
            },
          );
        } catch {
          // Such as a path with characters that may not be sent unescaped.
          response.writeHead(400, { "content-type": "text/plain; charset=utf-8" });
          response.end("Bad request");
          return;
        }
        forwarded.on("error", next);
        forwarded.end();
      });
    },
  };
}

export default defineConfig({
  plugins: [
    tanstackRouter({ target: "react", autoCodeSplitting: true }),
    react(),
    babel({ presets: [reactCompilerPreset()] }),
    tailwindcss(),
    gammaPageLoads(),
  ],
  resolve: {
    alias: [
      { find: "@", replacement: fileURLToPath(new URL("./src", import.meta.url)) },
      // It injects <style> elements, which the Content Security Policy blocks (see the file).
      {
        find: /^react-remove-scroll$/,
        replacement: fileURLToPath(new URL("./src/lib/remove-scroll.tsx", import.meta.url)),
      },
    ],
  },
  build: {
    // Gamma serves the build from its classpath (see app/build.gradle).
    outDir: "dist",
    emptyOutDir: true,
    assetsInlineLimit: 0,
    rolldownOptions: {
      output: {
        // The libraries change less often than Gamma's own code, so browsers keep them cached
        // across releases. Every page needs them, so they load together with the entry chunk.
        codeSplitting: {
          groups: [
            { name: "react", test: /node_modules[\\/](react|react-dom|scheduler)[\\/]/ },
            { name: "tanstack", test: /node_modules[\\/]@tanstack[\\/]/ },
            { name: "protobuf", test: /node_modules[\\/](@bufbuild|@connectrpc)[\\/]/ },
            { name: "radix", test: /node_modules[\\/](@radix-ui|radix-ui|@floating-ui)[\\/]/ },
            { name: "libs", test: /node_modules[\\/]/ },
          ],
        },
      },
    },
  },
  server: {
    port: 5173,
    strictPort: true,
    proxy: {
      // Everything else but the frontend's own files goes to Gamma as it is: calls, forms, images
      // and the sign-in endpoints. Page loads are forwarded by gammaPageLoads above.
      "^/(?!@|src/|node_modules/|assets/|img/|fonts/).*": {
        target: backend,
        changeOrigin: false,
      },
    },
  },
});
