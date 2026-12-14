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

const viteFiles = /^\/(@|src\/|node_modules\/|assets\/|img\/|fonts\/)/;

const shellHeader = "x-gamma-shell";

function gammaPageLoads(): Plugin {
  return {
    name: "gamma-page-loads",
    configureServer(server) {
      const target = new URL(backend);
      const send = target.protocol === "https:" ? httpsRequest : httpRequest;
      server.middlewares.use((request, response, next) => {
        const path = request.url ?? "";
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
      {
        find: /^react-remove-scroll$/,
        replacement: fileURLToPath(new URL("./src/lib/remove-scroll.tsx", import.meta.url)),
      },
    ],
  },
  build: {
    outDir: "dist",
    emptyOutDir: true,
    assetsInlineLimit: 0,
    rolldownOptions: {
      output: {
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
      "^/(?!@|src/|node_modules/|assets/|img/|fonts/).*": {
        target: backend,
        changeOrigin: false,
      },
    },
  },
});
