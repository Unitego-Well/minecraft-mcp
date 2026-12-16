import { execSync } from "node:child_process";
import { PORT_START, PORT_END, type ModStatus } from "../consts.js";
import { findMod, waitForMod, probePort } from "../discovery/scanner.js";
import { MCP } from "../mc/defaults.js";

type BoundInstance = ModStatus & { instanceId: string };

function hasIdentity(status: ModStatus): status is BoundInstance {
  return typeof status.instanceId === "string" && status.instanceId.length > 0
    && Number.isSafeInteger(status.pid) && status.pid > 0;
}

function sameInstance(first: BoundInstance, second: BoundInstance): boolean {
  return first.port === second.port && first.instanceId === second.instanceId && first.pid === second.pid;
}

export class ModClient {
  private binding: BoundInstance | null = null;
  private observed: BoundInstance | null = null;
  private issue: string | null = null;
  private invalidated = false;
  private needsControl = false;
  private modAlive = false;
  private observation = 0;
  private lastObserved = 0;
  private selection = 0;
  private launchedPort?: number;
  private mcProcess: ReturnType<typeof import("node:child_process").spawn> | null = null;

  get connected(): boolean {
    return this.binding !== null && this.modAlive && !this.invalidated;
  }

  getStatus() {
    return {
      connected: this.connected,
      backend: this.binding?.backend ?? null,
      loader: this.binding?.loader ?? null,
      version: this.binding?.version ?? null,
      port: this.binding?.port ?? null,
      processAlive: this.modAlive || (this.mcProcess !== null && this.mcProcess.exitCode === null && !this.mcProcess.signalCode),
      instanceId: this.binding?.instanceId ?? null,
      pid: this.binding?.pid ?? null,
      candidate: this.observed && (!this.binding || !sameInstance(this.binding, this.observed))
        ? { port: this.observed.port, instanceId: this.observed.instanceId, pid: this.observed.pid }
        : null,
      issue: this.issue,
      needsControl: this.needsControl,
    };
  }

  async discover(): Promise<BoundInstance | null> {
    const binding = this.binding;
    const port = binding?.port ?? this.launchedPort;
    return this.observe(binding, port === undefined ? findMod() : probePort(port));
  }

  async waitForConnection(timeoutMs: number = MCP.waitTimeoutMs): Promise<ModStatus | null> {
    if (this.binding) return this.discover();
    return this.observe(null, waitForMod(this.launchedPort ?? PORT_START, this.launchedPort ?? PORT_END, timeoutMs));
  }

  private async observe(binding: BoundInstance | null, probe: Promise<ModStatus | null>): Promise<BoundInstance | null> {
    const observation = ++this.observation;
    const selection = this.selection;
    const status = await probe;
    if (selection !== this.selection) return null;
    if (!binding && this.launchedPort !== undefined && status && status.pid !== this.mcProcess?.pid) {
      this.issue = "A different process owns the launch port. Check the desired Minecraft instance.";
      this.observed = null;
      return null;
    }
    if (this.binding !== binding) {
      if (!binding && status && hasIdentity(status) && this.binding
        && status.instanceGuard === true && sameInstance(this.binding, status) && !this.invalidated) return this.binding;
      return null;
    }
    if (observation < this.lastObserved) {
      return binding && status && hasIdentity(status) && status.instanceGuard === true
        && sameInstance(binding, status) && !this.invalidated ? binding : null;
    }
    this.lastObserved = observation;
    if (status && (!hasIdentity(status) || status.instanceGuard !== true || (binding && !sameInstance(binding, status)))) {
      this.invalidated = binding !== null;
      this.modAlive = false;
      this.observed = hasIdentity(status) && status.instanceGuard === true ? status : null;
      this.issue = this.observed
        ? "Minecraft instance replaced. Confirm candidate.instanceId with get_minecraft_status(selectInstanceId), then enter_control_mode."
        : "Minecraft mod lacks protected instance identity. Upgrade the game mod before connecting.";
      return null;
    }
    if (observation === this.observation || (!binding && status)) {
      this.observed = status && hasIdentity(status) ? status : null;
      this.modAlive = status !== null && !this.invalidated;
      if (!this.invalidated) this.issue = status ? null : "Minecraft runtime is temporarily unreachable.";
    }
    if (!status || !hasIdentity(status) || this.invalidated) return null;
    this.binding ??= status;
    return this.binding;
  }

  async checkAlive(): Promise<boolean> {
    return (await this.discover()) !== null;
  }

  async selectInstance(instanceId: string): Promise<void> {
    const previous = this.binding;
    const port = previous?.port ?? this.observed?.port;
    if (port === undefined) throw new Error("Call get_minecraft_status to discover the candidate first.");
    const status = await probePort(port);
    if (this.binding !== previous) throw new Error("Minecraft selection changed. Check status again.");
    if (!status || !hasIdentity(status) || status.instanceGuard !== true || status.instanceId !== instanceId) {
      throw new Error("Requested instance is not available on the selected port. Check status again.");
    }
    this.selection++;
    this.binding = status;
    this.observed = status;
    this.invalidated = false;
    this.modAlive = true;
    this.issue = null;
    this.needsControl = true;
  }

  async captureTarget(): Promise<BoundInstance> {
    const target = this.binding ?? await this.discover();
    if (!target) throw new Error(this.issue ?? "Minecraft runtime is not connected.");
    this.assertTarget(target);
    return target;
  }

  private assertTarget(target: BoundInstance): void {
    if (this.binding !== target || this.invalidated) {
      throw new Error(this.issue ?? "Minecraft selection changed. Check status before sending another command.");
    }
  }

  async sendCommand(method: string, params?: Record<string, unknown>, target?: BoundInstance): Promise<unknown> {
    target ??= await this.captureTarget();
    this.assertTarget(target);
    if (this.needsControl && method !== "enter_control_mode") {
      throw new Error("Enter control mode explicitly after selecting the Minecraft instance.");
    }
    if (method === "release_mouse") {
      return {mouse_released: false, platform: "internal", reason: "Native cursor changes are disabled"};
    }
    if (method === "paste_text" && !target.backend) method = "type_text";
    const result = await this.request(target, "/api/bound/cmd", {
      method: "POST",
      headers: { "Content-Type": "application/json" },
      body: JSON.stringify({ ...params, cmd: method }),
    });
    this.assertTarget(target);
    if (method === "enter_control_mode" && (result as { control_mode?: boolean } | null)?.control_mode === true) {
      this.needsControl = false;
    }
    return result;
  }

  private async request(target: BoundInstance, path: string, options: RequestInit = {}): Promise<unknown> {
    this.assertTarget(target);
    const observation = ++this.observation;
    try {
      const headers = new Headers(options.headers);
      headers.set("X-MCP-Instance-Id", target.instanceId);
      const resp = await fetch(`http://${MCP.bindAddress}:${target.port}${path}`, {
        ...options,
        signal: AbortSignal.timeout(25000),
        headers,
        redirect: "error",
      });
      this.assertTarget(target);
      if (resp.status === 409 || resp.status === 404) {
        this.invalidated = true;
        this.modAlive = false;
        this.issue = resp.status === 409
          ? "Minecraft instance rejected this request. Check status and explicitly select the instance."
          : "Minecraft server lacks the protected endpoint. Check status and upgrade the game mod if needed.";
        throw new Error(this.issue);
      }
      if (!resp.ok) {
        throw new Error(`Mod returned ${resp.status}: ${await resp.text()}`);
      }
      const result: unknown = await resp.json();
      this.assertTarget(target);
      if (observation === this.observation) {
        this.modAlive = true;
        this.issue = null;
      }
      return result;
    } catch (error) {
      if (error instanceof TypeError && this.binding === target && !this.invalidated && observation === this.observation) {
        this.modAlive = false;
        this.issue = "Minecraft connection failed. The current instance binding is retained.";
      }
      throw error;
    }
  }

  async screenshot(params: Record<string, unknown> = {}, target?: BoundInstance): Promise<unknown> {
    target ??= await this.captureTarget();
    const query = new URLSearchParams();
    if (params.maxSize !== undefined) query.set("maxSize", String(params.maxSize));
    return this.request(target, "/api/bound/screenshot?" + query);
  }

  async screenshotToFile(params: Record<string, unknown>): Promise<unknown> {
    return this.sendCommand("screenshot_to_file", {maxSize: params.maxSize, path: params.path});
  }

  assertLaunchAvailable() {
    const previous = this.mcProcess;
    const otherInstance = this.binding && this.binding.pid !== previous?.pid;
    if (otherInstance || (previous && previous.exitCode === null && !previous.signalCode)) {
      throw new Error("This bridge already owns a Minecraft instance. Use a separate port and bridge for another client.");
    }
  }

  setMcProcess(proc: ReturnType<typeof import("node:child_process").spawn>, port?: number) {
    // A deliberate new launch retires the previous owned process, including outstanding probes.
    this.selection++;
    this.binding = null;
    this.observed = null;
    this.invalidated = false;
    this.modAlive = false;
    this.needsControl = false;
    this.issue = null;
    this.launchedPort = port;
    this.mcProcess = proc;
    proc.once("error", () => {
      if (this.mcProcess === proc) this.mcProcess = null;
    });
  }

  getMcProcess() {
    return this.mcProcess;
  }

  killMc() {
    if (this.mcProcess?.pid && this.mcProcess.exitCode === null && !this.mcProcess.signalCode) {
      if (process.platform === "win32") {
        try { execSync(`taskkill /PID ${this.mcProcess.pid} /T /F`, { stdio: "ignore", windowsHide: true }); } catch {}
      } else {
        this.mcProcess.kill("SIGTERM");
      }
      this.mcProcess = null;
      this.launchedPort = undefined;
      this.selection++;
      this.binding = null;
      this.observed = null;
      this.modAlive = false;
      this.invalidated = false;
      this.needsControl = true;
    }
  }
}
