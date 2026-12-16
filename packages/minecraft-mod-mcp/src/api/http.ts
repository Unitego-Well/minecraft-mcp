import { createServer, type Server, type IncomingMessage, type ServerResponse } from "node:http";
import type { ModClient } from "./modClient.js";
import { MOD, MCP } from "../mc/defaults.js";

export function createApiApp(mod: ModClient): Server {
  const server = createServer(async (req: IncomingMessage, res: ServerResponse) => {
    const url = new URL(req.url ?? "/", `http://${MCP.bindAddress}`);
    const path = url.pathname;

    res.setHeader("Content-Type", "application/json");

    try {
      if (req.headers.origin) {
        res.statusCode = 403;
        res.end(JSON.stringify({error: "Local MCP clients only"}));
        return;
      }
      if (req.method === "GET" && path === "/api/status") {
        const rt = typeof (globalThis as any).Deno !== "undefined" ? "deno" : typeof (globalThis as any).Bun !== "undefined" ? "bun" : "node";
        res.end(JSON.stringify({
          ok: true,
          type: MOD.httpServerName,
          runtime: rt,
          mod: mod.getStatus(),
        }));
        return;
      }

      if (req.method === "POST" && path === "/api/discover") {
        const status = await mod.discover();
        res.end(JSON.stringify(status || { error: mod.getStatus().issue ?? "mod not found" }));
        return;
      }

      if (req.method === "POST" && path === "/api/kill") {
        mod.killMc();
        res.end(JSON.stringify({ killed: true }));
        return;
      }

      if (req.method === "POST" && (path === "/api/launch" || path === "/api/cmd")) {
        const [body, target] = await Promise.all([
          readBody(req),
          path === "/api/cmd" ? mod.captureTarget() : undefined,
        ]);

        if (path === "/api/launch") {
          const {launchMinecraft} = await import("../mcp/handlers.js");
          const request = body as {version?: string; loader?: string} | null;
          res.end(JSON.stringify(await launchMinecraft({version: request?.version, loader: request?.loader}, mod)));
          return;
        }

        if (!body || typeof body !== "object") {
          res.statusCode = 400;
          res.end(JSON.stringify({ error: "invalid body" }));
          return;
        }

        const method = String((body as any).cmd || (body as any).method || "");
        if (!method) {
          res.statusCode = 400;
          res.end(JSON.stringify({ error: "missing cmd/method" }));
          return;
        }

        const params = ((body as any).params && typeof (body as any).params === "object")
          ? (body as any).params
          : body;
        const result = await mod.sendCommand(method, params, target);
        res.end(JSON.stringify(result));
        return;
      }

      res.statusCode = 404;
      res.end(JSON.stringify({ error: "not found" }));
    } catch (err: any) {
      res.statusCode = 502;
      res.end(JSON.stringify({ error: err.message }));
    }
  });

  return server;
}

function readBody(req: IncomingMessage): Promise<any> {
  return new Promise((resolve, reject) => {
    const chunks: Buffer[] = [];
    req.on("data", (chunk) => chunks.push(chunk));
    req.on("end", () => {
      if (chunks.length === 0) return resolve(null);
      try {
        resolve(JSON.parse(Buffer.concat(chunks).toString("utf-8")));
      } catch {
        resolve(null);
      }
    });
    req.on("error", reject);
  });
}
