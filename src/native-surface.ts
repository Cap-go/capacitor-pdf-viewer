import { Capacitor } from '@capacitor/core';
import {
  NativeSurfaceClient,
  NativeViewController,
  type NativeViewPlacement,
  type SendSurfaceCommandResult,
  type SurfaceTelemetry,
} from '@capgo/capacitor-native-surface';

import type { PdfScrollMode, PdfSourceType } from './definitions';

/**
 * Rendering mode for {@link PdfViewerSurface}.
 *
 * - `'canvas'` (Mode A): Streams live native PDF pages rendered via PDFKit (iOS) / Pdfium (Android)
 *   into a DOM `<canvas>` with pan, pinch-to-zoom, and full CSS compositing.
 * - `'same-layer'` (Mode B): Mounts a genuine `PDFView` (iOS) / `PdfViewerView` (Android)
 *   via `@capgo/capacitor-native-surface`'s `NativeViewController`. On Android it resolves to a clipped
 *   overlay above the WebView, so CSS z-index and transforms do not apply to the view.
 */
export type PdfViewerSurfaceMode = 'canvas' | 'same-layer';

/**
 * Document load parameters accepted by {@link PdfViewerSurface.load}.
 */
export interface PdfViewerSurfaceLoadOptions {
  /**
   * PDF location: file URL, device path, https URL, or base64 (raw or `data:` URI).
   */
  source: string;
  /**
   * Explicit source kind (`'file'`, `'path'`, `'url'`, or `'base64'`).
   */
  sourceType?: PdfSourceType;
  /**
   * HTTP headers used when downloading a remote URL source.
   */
  headers?: Record<string, string>;
  /**
   * Password for encrypted PDFs.
   */
  password?: string;
  /**
   * Initial 1-based page number to display after loading.
   */
  page?: number;
  /**
   * Initial zoom multiplier (`0.5`..`6`).
   */
  zoom?: number;
}

/**
 * Configuration options for {@link PdfViewerSurface}.
 */
export interface PdfViewerSurfaceOptions {
  /**
   * Surface rendering mode (`'canvas'` for Mode A GPU-to-Canvas, `'same-layer'` for Mode B native view).
   *
   * @default 'canvas'
   */
  mode?: PdfViewerSurfaceMode;
  /**
   * Optional stable surface identifier.
   */
  surfaceId?: string;
  /**
   * Optional initial PDF source (file URL, device path, https URL, or base64).
   */
  source?: string;
  /**
   * Explicit source kind for the initial document.
   */
  sourceType?: PdfSourceType;
  /**
   * Optional HTTP headers for remote initial `source`.
   */
  headers?: Record<string, string>;
  /**
   * Optional password for an encrypted initial document.
   */
  password?: string;
  /**
   * Initial 1-based page number.
   *
   * @default 1
   */
  page?: number;
  /**
   * Initial zoom multiplier (`0.5`..`6`).
   *
   * @default 1
   */
  zoom?: number;
  /**
   * Scroll mode for Mode B `'same-layer'` hosting (`'continuous'` or `'single'`).
   *
   * @default 'continuous'
   */
  scrollMode?: PdfScrollMode;
  /**
   * Target FPS for Mode A `'canvas'` streaming.
   *
   * @default 60
   */
  fps?: number;
  /**
   * Target H.264 bitrate in bits/sec for Mode A `'canvas'` streaming.
   *
   * @default 12000000
   */
  bitrate?: number;
  /**
   * Optional fixed pixel width for Mode A `'canvas'` streaming.
   */
  width?: number;
  /**
   * Optional fixed pixel height for Mode A `'canvas'` streaming.
   */
  height?: number;
  /**
   * Prefer OffscreenCanvas Web Worker decoding in Mode A `'canvas'` streaming.
   *
   * @default true
   */
  useWorker?: boolean;
  /**
   * Forward pointer and pinch gestures from the `<canvas>` to the native PDF producer.
   *
   * @default true
   */
  forwardInput?: boolean;
  /**
   * Automatically resize the Mode A `'canvas'` stream when the canvas element resizes (iOS only).
   *
   * On Android, `@capgo/capacitor-native-surface` keeps the stream at the size it was started with, so this
   * option is ignored (always off): after a rotation or another aspect ratio change, the canvas scales the old
   * frame size. Set `object-fit: contain` on your own `<canvas>` to avoid distortion (the canvas created inside
   * a container element already has it), and call `stop()` then `start()` to stream at the new size. Restarting
   * reopens the document, page and zoom from these options. Mode B `'same-layer'` resizes natively on both platforms.
   *
   * @default true
   */
  autoResize?: boolean;
  /**
   * Placement strategy for Mode B `'same-layer'` hosting. Android resolves `'same-layer'` to `'overlay'`;
   * check `resolvedPlacement` after `start()` before relying on DOM content covering the view.
   *
   * @default 'same-layer'
   */
  placement?: NativeViewPlacement;
  /**
   * Optional enclosing overflow scroll container for Mode B `'same-layer'` embedding.
   */
  scrollContainer?: HTMLElement | null;
  /**
   * Additional producer/provider string options.
   */
  options?: Record<string, string>;
  /**
   * Called ~2x/sec with live Mode A streaming telemetry.
   */
  onTelemetry?: (stats: SurfaceTelemetry) => void;
  /**
   * Called on unrecoverable Mode A transport or decoder error.
   */
  onError?: (error: Error) => void;
}

function buildLoadPayload(options: PdfViewerSurfaceLoadOptions): Record<string, string> {
  const payload: Record<string, string> = {
    source: options.source,
  };
  if (options.sourceType !== undefined) {
    payload.sourceType = options.sourceType;
  }
  if (options.headers && Object.keys(options.headers).length > 0) {
    payload.headers = JSON.stringify(options.headers);
  }
  if (options.password !== undefined) {
    payload.password = options.password;
  }
  if (typeof options.page === 'number' && Number.isFinite(options.page)) {
    payload.page = String(Math.max(1, Math.round(options.page)));
  }
  if (typeof options.zoom === 'number' && Number.isFinite(options.zoom)) {
    payload.zoom = String(options.zoom);
  }
  return payload;
}

function buildNativeOptions(options: PdfViewerSurfaceOptions): Record<string, string> {
  const nativeOptions: Record<string, string> = { ...(options.options ?? {}) };
  if (options.source) {
    Object.assign(
      nativeOptions,
      buildLoadPayload({
        source: options.source,
        sourceType: options.sourceType,
        headers: options.headers,
        password: options.password,
        page: options.page,
        zoom: options.zoom,
      }),
    );
  } else {
    if (typeof options.page === 'number' && Number.isFinite(options.page)) {
      nativeOptions.page = String(Math.max(1, Math.round(options.page)));
    }
    if (typeof options.zoom === 'number' && Number.isFinite(options.zoom)) {
      nativeOptions.zoom = String(options.zoom);
    }
  }
  if (options.scrollMode !== undefined) {
    nativeOptions.scrollMode = options.scrollMode;
  }
  return nativeOptions;
}

/**
 * Whether the canvas was handed to a worker with `transferControlToOffscreen()`. That is permanent: the
 * element can never be rendered to or transferred again, and the only trace is that resizing it throws.
 */
function isTransferredCanvas(canvas: HTMLCanvasElement): boolean {
  try {
    const { width } = canvas;
    canvas.width = width;
    return false;
  } catch {
    return true;
  }
}

/**
 * High-level helper integrating `@capgo/capacitor-pdf-viewer` with `@capgo/capacitor-native-surface`.
 *
 * Supports:
 * - `mode: 'canvas'` (Mode A): streams live native PDF frames via `NativeSurfaceClient` (`producer: 'pdf-viewer'`).
 * - `mode: 'same-layer'` (Mode B): mounts a genuine `PDFView` / `PdfViewerView` via `NativeViewController` (`viewType: 'pdf-viewer-view'`).
 */
export class PdfViewerSurface {
  public readonly mode: PdfViewerSurfaceMode;
  public readonly surfaceId: string;
  public resolvedPlacement?: NativeViewPlacement;

  private readonly element: HTMLElement;
  private readonly options: PdfViewerSurfaceOptions;
  private client: NativeSurfaceClient | null = null;
  private viewController: NativeViewController | null = null;
  private managedCanvas: HTMLCanvasElement | null = null;
  private replacedCanvas: HTMLCanvasElement | null = null;
  private pendingOperation: Promise<void> | null = null;

  constructor(element: HTMLCanvasElement | HTMLElement, options: PdfViewerSurfaceOptions = {}) {
    this.element = element;
    this.options = options;
    this.mode = options.mode ?? 'canvas';
    this.surfaceId = options.surfaceId ?? `pdf_${Math.random().toString(36).slice(2, 10)}`;
  }

  /**
   * Starts the Mode A GPU-to-Canvas PDF stream or mounts the Mode B native PDF view.
   *
   * If startup fails, everything it created is released and `start()` can be called again.
   *
   * With worker decoding, a canvas can only be used for one stream. When you restart on your own `<canvas>`,
   * a copy without your event listeners takes its place in the DOM until `stop()` puts the original back.
   * Pass a container element instead if you need stable listeners.
   */
  public async start(): Promise<void> {
    return this.enqueue(async () => {
      if (this.client || this.viewController) return;
      try {
        await this.startSurface();
      } catch (error) {
        await this.release().catch(() => undefined);
        throw error;
      }
    });
  }

  /**
   * Stops the active Mode A stream or unmounts the Mode B native PDF view.
   *
   * If a `start()` is still pending, waits for it to settle first.
   */
  public async stop(): Promise<void> {
    return this.enqueue(() => this.release());
  }

  /** Runs lifecycle operations one at a time, immediately when none is pending. */
  private enqueue(operation: () => Promise<void>): Promise<void> {
    const run = this.pendingOperation ? this.pendingOperation.then(operation) : operation();
    const settled = run
      .catch(() => undefined)
      .then(() => {
        if (this.pendingOperation === settled) this.pendingOperation = null;
      });
    this.pendingOperation = settled;
    return run;
  }

  private async startSurface(): Promise<void> {
    const nativeOptions = buildNativeOptions(this.options);

    if (this.mode === 'same-layer') {
      this.viewController = new NativeViewController(this.element, {
        surfaceId: this.surfaceId,
        viewType: 'pdf-viewer-view',
        placement: this.options.placement ?? 'same-layer',
        scrollContainer: this.options.scrollContainer,
        options: nativeOptions,
      });
      this.resolvedPlacement = await this.viewController.mount();
      return;
    }

    const canvas = this.resolveCanvasElement();
    this.client = new NativeSurfaceClient(canvas, {
      surfaceId: this.surfaceId,
      producer: 'pdf-viewer',
      width: this.options.width,
      height: this.options.height,
      fps: this.options.fps ?? 60,
      bitrate: this.options.bitrate ?? 12_000_000,
      useWorker: this.options.useWorker,
      forwardInput: this.options.forwardInput,
      // Android keeps the stream at its start size, so resizing the decoder would stretch the PDF.
      autoResize: Capacitor.getPlatform() === 'android' ? false : this.options.autoResize,
      options: nativeOptions,
      onTelemetry: this.options.onTelemetry,
      onError: this.options.onError,
    });
    await this.client.start();
  }

  private async release(): Promise<void> {
    try {
      await this.client?.stop();
      await this.viewController?.unmount();
    } finally {
      this.client = null;
      this.viewController = null;
      if (this.replacedCanvas) {
        this.managedCanvas?.replaceWith(this.replacedCanvas);
        this.replacedCanvas = null;
      }
      this.managedCanvas?.remove();
      this.managedCanvas = null;
    }
  }

  /**
   * Navigates to a 1-based page number (Mode A `'canvas'` mode).
   */
  public async setPage(page: number): Promise<SendSurfaceCommandResult> {
    return this.sendCommand('setPage', {
      page: String(Math.max(1, Math.round(page))),
    });
  }

  /**
   * Advances to the next page when available (Mode A `'canvas'` mode).
   */
  public async nextPage(): Promise<SendSurfaceCommandResult> {
    return this.sendCommand('nextPage');
  }

  /**
   * Moves to the previous page when available (Mode A `'canvas'` mode).
   */
  public async prevPage(): Promise<SendSurfaceCommandResult> {
    return this.sendCommand('prevPage');
  }

  /**
   * Sets the zoom multiplier relative to fit scale (`0.5`..`6`, Mode A `'canvas'` mode).
   */
  public async setZoom(scale: number): Promise<SendSurfaceCommandResult> {
    return this.sendCommand('setZoom', {
      zoom: String(scale),
      scale: String(scale),
    });
  }

  /**
   * Loads a PDF from a URL, device file path, or base64 string (Mode A `'canvas'` mode).
   */
  public async load(sourceOrOptions: string | PdfViewerSurfaceLoadOptions): Promise<SendSurfaceCommandResult> {
    const loadOptions: PdfViewerSurfaceLoadOptions =
      typeof sourceOrOptions === 'string' ? { source: sourceOrOptions } : sourceOrOptions;
    return this.sendCommand('load', buildLoadPayload(loadOptions));
  }

  /**
   * Sends an arbitrary structured command to the active Mode A `'pdf-viewer'` producer.
   */
  public async sendCommand(command: string, payload?: Record<string, string>): Promise<SendSurfaceCommandResult> {
    if (!this.client) {
      return { result: {} };
    }
    return this.client.sendCommand(command, payload);
  }

  /**
   * Requests a fresh H.264 keyframe in Mode A `'canvas'` mode.
   */
  public requestKeyFrame(): void {
    this.client?.requestKeyFrame();
  }

  /**
   * Shows or hides a Mode B `'same-layer'` native PDF view without destroying its state.
   */
  public async setVisible(visible: boolean): Promise<void> {
    await this.viewController?.setVisible(visible);
  }

  /**
   * Synchronizes Mode B `'same-layer'` native PDF view geometry with its DOM element.
   */
  public async syncGeometry(): Promise<void> {
    await this.viewController?.syncGeometry();
  }

  private resolveCanvasElement(): HTMLCanvasElement {
    if (this.element.tagName.toLowerCase() === 'canvas') {
      const original = this.element as HTMLCanvasElement;
      if (!isTransferredCanvas(original)) return original;
      const replacement = original.cloneNode(false) as HTMLCanvasElement;
      original.replaceWith(replacement);
      this.replacedCanvas = original;
      this.managedCanvas = replacement;
      return replacement;
    }
    const canvas = document.createElement('canvas');
    canvas.style.display = 'block';
    canvas.style.width = '100%';
    canvas.style.height = '100%';
    // Android streams keep their startup size, so letterbox instead of stretching after a resize.
    canvas.style.objectFit = 'contain';
    canvas.style.touchAction = 'none';
    this.element.appendChild(canvas);
    this.managedCanvas = canvas;
    return canvas;
  }
}
