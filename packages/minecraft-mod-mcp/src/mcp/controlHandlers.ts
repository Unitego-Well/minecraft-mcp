import type {McpServer} from "@modelcontextprotocol/sdk/server/mcp.js";
import type {ModClient} from "../api/modClient.js";
import {z} from "zod";
import {CONTROL_TOOLS} from "./controlTools.js";

const CONTROL_RESPONSE_SCHEMA = z.object({
    ok: z.boolean(),
    data: z.record(z.unknown()).nullable(),
    error: z.object({code: z.string(), message: z.string()}).nullable(),
});

export function registerControlHandlers(server: McpServer, mod: ModClient): void {
    for (const tool of CONTROL_TOOLS) {
        server.registerTool(tool.name, {
            description: tool.description,
            inputSchema: tool.inputSchema,
            outputSchema: CONTROL_RESPONSE_SCHEMA.shape,
            annotations: {
                readOnlyHint: false,
                destructiveHint: true,
                idempotentHint: false,
                openWorldHint: false,
            },
        }, async (params: Record<string, unknown>) => {
            try {
                const target = await mod.captureTarget();
                const raw = await mod.sendCommand(tool.name, params, target);
                const parsed = CONTROL_RESPONSE_SCHEMA.safeParse(
                    typeof raw === "object" && raw !== null && !Array.isArray(raw)
                        ? {
                            ok: (raw as Record<string, unknown>).ok,
                            data: (raw as Record<string, unknown>).data ?? null,
                            error: (raw as Record<string, unknown>).error ?? null
                        }
                        : null,
                );
                if (!parsed.success || parsed.data.ok === (parsed.data.error !== null)) {
                    return failure("INVALID_RESPONSE", "Game control returned an invalid structured response.");
                }
                const result = parsed.data;
                const content: Array<{type: "text"; text: string} | {type: "image"; mimeType: string; data: string}> = [];
                if (tool.name === "live_control" && result.ok && params.image === true) {
                    try {
                        const capture = await mod.screenshot({maxSize: params.maxSize}, target) as {original: string};
                        const prefix = "data:image/png;base64,";
                        if (!capture.original?.startsWith(prefix)) throw new Error("Expected a game PNG.");
                        content.push({type: "image", mimeType: "image/png", data: capture.original.slice(prefix.length)});
                    } catch (error) {
                        // Preserve the command receipt. A frame failure must not cause a mutation to be replayed.
                        if (result.data) result.data.imageError = error instanceof Error ? error.message : "Capture failed.";
                    }
                }
                content.unshift({type: "text", text: JSON.stringify(result)});
                return {
                    content,
                    structuredContent: result,
                    isError: !result.ok,
                };
            } catch (error: unknown) {
                return failure("TRANSPORT_ERROR", error instanceof Error ? error.message : "Game control request failed.");
            }
        });
    }
}

function failure(code: string, message: string) {
    const result = {ok: false, data: null, error: {code, message}};
    return {
        content: [{type: "text" as const, text: JSON.stringify(result)}],
        structuredContent: result,
        isError: true,
    };
}
