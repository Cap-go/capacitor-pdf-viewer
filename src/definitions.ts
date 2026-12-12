import type { PluginListenerHandle } from '@capacitor/core';

/**
 * How the `source` string should be interpreted.
 * When omitted, the plugin infers the type from the string shape.
 *
 * @since 8.0.0
 */
export type PdfSourceType = 'file' | 'path' | 'url' | 'base64';

/**
 * Presentation mode for the viewer.
 *
 * - `fullscreen`: covers the app with a native or browser overlay.
 * - `inline`: places the viewer over a DOM element identified by `elementId`.
 * - `underWebView`: native PDF behind a transparent WebView (see `toBack`); use HTML for chrome. iOS and Android only.
 *
 * @since 8.0.0
 */
export type PdfDisplayMode = 'fullscreen' | 'inline' | 'underWebView';

/**
 * Page scrolling behavior.
 *
 * - `continuous`: pages flow vertically as one scrollable document.
 * - `single`: one page at a time.
 *
 * @since 8.0.0
 */
export type PdfScrollMode = 'continuous' | 'single';

/**
 * Layout rectangle for `underWebView` / `toBack` presentation, in CSS pixels relative to the WebView viewport.
 * Omit width and height to fill the WebView bounds.
 *
 * @since 8.0.0
 */
export interface PdfLayoutOptions {
  /**
   * Horizontal origin in CSS pixels from the WebView viewport left edge.
   */
  x?: number;
  /**
   * Vertical origin in CSS pixels from the WebView viewport top edge.
   */
  y?: number;
  /**
   * Width in CSS pixels. When omitted, or when the value is `0` or negative, fills the WebView width.
   */
  width?: number;
  /**
   * Height in CSS pixels. When omitted, or when the value is `0` or negative, fills the WebView height.
   */
  height?: number;
}

/**
 * Options for {@link PdfViewerPlugin.open}.
 *
 * @since 8.0.0
 */
export interface OpenPdfOptions {
  /**
   * PDF location: file URL, device path, https URL, or base64 (raw or `data:` URI).
   *
   * @example "https://example.com/invoice.pdf"
   * @example "/var/mobile/Containers/Data/invoice.pdf"
   */
  source: string;
  /**
   * Explicit source kind. When omitted:
   * - `data:` or raw base64 without a scheme => `base64`
   * - `http`/`https` => `url`
   * - otherwise => `file` (treated like a path or file URL; `path` is an alias on native)
   *
   * @since 8.0.0
   */
  sourceType?: PdfSourceType;
  /**
   * HTTP headers used when downloading an https `url` source (for example auth tokens).
   *
   * @since 8.0.0
   */
  headers?: Record<string, string>;
  /**
   * Password for encrypted PDFs on iOS and Android.
   * On web the password cannot be injected into the browser viewer; the browser may still prompt.
   *
   * @since 8.0.0
   */
  password?: string;
  /**
   * How to present the viewer.
   *
   * @default 'fullscreen'
   * @since 8.0.0
   */
  mode?: PdfDisplayMode;
  /**
   * Shorthand for `mode: 'underWebView'`. When true, the native PDF is placed behind a transparent WebView
   * so your HTML controls sit on top. Implies `nativeUi: false`.
   *
   * On web, `toBack: true` and `mode: 'underWebView'` are rejected.
   *
   * @default false
   * @platform android, ios
   * @since 8.0.0
   */
  toBack?: boolean;
  /**
   * When false, hides all native chrome (close button, toolbars). Defaults to false when `toBack` or
   * `mode` is `underWebView`, otherwise true for fullscreen.
   *
   * On web, `nativeUi: false` with `mode: 'fullscreen'` is rejected. Use `inline` mode with `elementId`,
   * or keep `nativeUi` enabled.
   *
   * With native UI in fullscreen mode, the viewer can also be dismissed (emitting `close`) by the Android
   * system back gesture, the iOS VoiceOver escape gesture or hardware Esc key, and Escape on web. On web, Escape is
   * handled while focus is on the overlay's own controls; once focus is inside the browser's built-in PDF viewer,
   * that viewer consumes key events (they never reach the page), so use the Close button or Shift+Tab out first.
   *
   * @since 8.0.0
   */
  nativeUi?: boolean;
  /**
   * Layout for `underWebView` / `toBack`. Ignored for inline and classic fullscreen overlay.
   *
   * @since 8.0.0
   */
  layout?: PdfLayoutOptions;
  /**
   * DOM element id used when `mode` is `inline`.
   * Native code measures this element and places the viewer over it. On iOS and Android the viewer measures the
   * element again and follows it when the WebView is resized (rotation, folding or unfolding a foldable,
   * multi-window resize). It does not follow page scrolling.
   *
   * @since 8.0.0
   */
  elementId?: string;
  /**
   * Initial page, 1-based.
   *
   * @since 8.0.0
   */
  page?: number;
  /**
   * Scroll behavior inside the viewer.
   *
   * @default 'continuous'
   * @since 8.0.0
   */
  scrollMode?: PdfScrollMode;
  /**
   * Background color for the area around and between PDF pages (`#RRGGBB` or `#AARRGGBB`).
   * When omitted or invalid, Android uses black (a transparent canvas in `underWebView` mode or when `toBack` is true)
   * and iOS uses `systemBackground` (clear in `underWebView`).
   * On web this colors the viewer host around the embedded browser PDF frame.
   *
   * @platform android, ios, web
   * @since 8.0.0
   */
  backgroundColor?: string;
}

/**
 * Result returned after a PDF successfully opens.
 *
 * @since 8.0.0
 */
export interface OpenPdfResult {
  /**
   * Total number of pages in the document.
   */
  pageCount: number;
  /**
   * Current page, 1-based.
   */
  page: number;
}

/**
 * Options for {@link PdfViewerPlugin.goToPage}.
 *
 * @since 8.0.0
 */
export interface GoToPageOptions {
  /**
   * Target page, 1-based.
   */
  page: number;
}

/**
 * Options for {@link PdfViewerPlugin.setZoom}.
 *
 * @since 8.0.0
 */
export interface SetZoomOptions {
  /**
   * Zoom multiplier. `1` is the default fit scale on native.
   */
  scale: number;
}

/**
 * Options for {@link PdfViewerPlugin.setBackgroundColor}.
 *
 * @since 8.0.0
 */
export interface SetBackgroundColorOptions {
  /**
   * Hex color (`#RRGGBB` or `#AARRGGBB`) applied around and between PDF pages.
   */
  color: string;
}

/**
 * Result from {@link PdfViewerPlugin.getViewerBackgroundColor}.
 *
 * @since 8.0.0
 */
export interface ViewerBackgroundColorResult {
  /**
   * Active viewer background as `#AARRGGBB` (native canvas / PDF view).
   */
  color: string;
}

/**
 * Options for {@link PdfViewerPlugin.setE2eHarnessLabel} (example app Maestro harness).
 *
 * @since 8.0.0
 */
export interface SetE2eHarnessLabelOptions {
  /**
   * Label mirrored to a native on-screen view for Maestro `assertVisible`.
   */
  text: string;
}

/**
 * Example app Maestro harness persistence across process restarts.
 *
 * @since 8.0.0
 */
export interface E2eHarnessState {
  /**
   * When true, the bundled auto E2E sequence already passed in this install.
   */
  autoPassComplete: boolean;
}

/**
 * Current page payload.
 *
 * @since 8.0.0
 */
export interface PdfCurrentPageResult {
  /**
   * Current page, 1-based.
   */
  page: number;
}

/**
 * Page count payload.
 *
 * @since 8.0.0
 */
export interface PdfPageCountResult {
  /**
   * Total number of pages.
   */
  pageCount: number;
}

/**
 * Plugin version payload from {@link PdfViewerPlugin.getPluginVersion}.
 *
 * @since 8.0.0
 */
export interface PluginVersionResult {
  /**
   * Version identifier returned by the platform implementation (`native` on iOS/Android, `web` on web).
   */
  version: string;
}

/**
 * Payload for the `load` event.
 *
 * @since 8.0.0
 */
export interface PdfLoadEvent {
  /**
   * Total number of pages.
   */
  pageCount: number;
  /**
   * Current page, 1-based.
   */
  page: number;
}

/**
 * Payload for the `pageChange` event.
 *
 * @since 8.0.0
 */
export interface PdfPageChangeEvent {
  /**
   * Current page, 1-based.
   */
  page: number;
  /**
   * Total number of pages.
   */
  pageCount: number;
}

/**
 * Payload for the `zoomChange` event.
 *
 * @since 8.0.0
 */
export interface PdfZoomChangeEvent {
  /**
   * Zoom multiplier relative to the fit default (`1` is width fit on native).
   */
  scale: number;
}

/**
 * Payload for the `error` event.
 *
 * @since 8.0.0
 */
export interface PdfErrorEvent {
  /**
   * Human-readable error message.
   */
  message: string;
}

/**
 * Payload for the `close` event (empty object).
 *
 * @since 8.0.0
 */
export type PdfCloseEvent = Record<string, never>;

/**
 * Payload for the `linkTap` event.
 *
 * @since 8.0.0
 */
export interface PdfLinkTapEvent {
  /**
   * Destination URL of the tapped link.
   */
  url: string;
}

/**
 * Native PDF viewer for Capacitor (PDFKit on iOS, Pdfium on Android, browser viewer on web).
 *
 * @since 8.0.0
 */
export interface PdfViewerPlugin {
  /**
   * Open a PDF from a file, path, URL, or base64 source.
   *
   * @since 8.0.0
   * @example
   * ```typescript
   * const result = await PdfViewer.open({
   *   source: 'https://example.com/manual.pdf',
   *   headers: { Authorization: 'Bearer token' },
   *   mode: 'fullscreen',
   * });
   * ```
   */
  open(options: OpenPdfOptions): Promise<OpenPdfResult>;

  /**
   * Close the active viewer and remove any overlay.
   *
   * @since 8.0.0
   */
  close(): Promise<void>;

  /**
   * Jump to a 1-based page number in the open document.
   *
   * @since 8.0.0
   */
  goToPage(options: GoToPageOptions): Promise<void>;

  /**
   * Move to the next page when one exists.
   *
   * On web the browser PDF viewer does not report total pages, so {@link PdfViewerPlugin.getPageCount}
   * stays at `1` and this method cannot advance past page `1` unless you call {@link PdfViewerPlugin.goToPage}
   * with a higher page number yourself.
   *
   * @since 8.0.0
   */
  nextPage(): Promise<void>;

  /**
   * Move to the previous page when one exists.
   *
   * On web, page navigation follows the same limitations as {@link PdfViewerPlugin.nextPage}.
   *
   * @since 8.0.0
   */
  previousPage(): Promise<void>;

  /**
   * Set the zoom scale multiplier (`1` is the default fit scale on native).
   * On web this resolves without changing the browser viewer zoom.
   *
   * @since 8.0.0
   */
  setZoom(options: SetZoomOptions): Promise<void>;

  /**
   * Set the viewer background color while a PDF is open.
   *
   * @since 8.0.0
   */
  setBackgroundColor(options: SetBackgroundColorOptions): Promise<void>;

  /**
   * Read the rendered viewer background while a PDF is open (example app E2E harness).
   *
   * @since 8.0.0
   */
  getViewerBackgroundColor(): Promise<ViewerBackgroundColorResult>;

  /**
   * Mirror E2E status text to a native on-screen label (example app Maestro harness).
   *
   * @since 8.0.0
   */
  setE2eHarnessLabel(options: SetE2eHarnessLabelOptions): Promise<void>;

  /**
   * Persist Maestro harness state for the example app (SharedPreferences / UserDefaults).
   *
   * @since 8.0.0
   */
  setE2eHarnessState(options: E2eHarnessState): Promise<void>;

  /**
   * Read Maestro harness state for the example app.
   *
   * @since 8.0.0
   */
  getE2eHarnessState(): Promise<E2eHarnessState>;

  /**
   * Read the total page count of the open document.
   *
   * On web this always returns `1` because the embedded browser PDF viewer does not expose
   * a reliable page count to JavaScript.
   *
   * @since 8.0.0
   */
  getPageCount(): Promise<PdfPageCountResult>;

  /**
   * Read the current 1-based page index.
   *
   * On web this reflects the last page set by {@link PdfViewerPlugin.open} or
   * {@link PdfViewerPlugin.goToPage} only; scrolling inside the browser viewer does not update it.
   *
   * @since 8.0.0
   */
  getCurrentPage(): Promise<PdfCurrentPageResult>;

  /**
   * Hide the PDF viewer layer without unloading the document.
   *
   * Android and web accept this in any open mode (fullscreen, inline, or underWebView).
   * iOS accepts it only in `underWebView` or `inline` mode and rejects other modes.
   *
   * @since 8.0.0
   */
  hide(): Promise<void>;

  /**
   * Show the PDF viewer layer after {@link PdfViewerPlugin.hide}.
   *
   * Android and web accept this in any open mode. iOS accepts it only in `underWebView` or `inline` mode.
   *
   * @since 8.0.0
   */
  show(): Promise<void>;

  /**
   * Reposition or resize the native PDF when using `underWebView` / `toBack`.
   *
   * On web this call is rejected because under-WebView presentation is not available.
   *
   * @since 8.0.0
   */
  updateLayout(options: PdfLayoutOptions): Promise<void>;

  /**
   * Get the native or web implementation version marker.
   *
   * @since 8.0.0
   */
  getPluginVersion(): Promise<PluginVersionResult>;

  /**
   * Listen for successful PDF load.
   *
   * @since 8.0.0
   */
  addListener(eventName: 'load', listenerFunc: (event: PdfLoadEvent) => void): Promise<PluginListenerHandle>;

  /**
   * Listen for page changes while the user scrolls or when {@link PdfViewerPlugin.goToPage} runs.
   *
   * @since 8.0.0
   */
  addListener(
    eventName: 'pageChange',
    listenerFunc: (event: PdfPageChangeEvent) => void,
  ): Promise<PluginListenerHandle>;

  /**
   * Listen for zoom changes from pinch gestures or {@link PdfViewerPlugin.setZoom}.
   *
   * @since 8.0.0
   */
  addListener(
    eventName: 'zoomChange',
    listenerFunc: (event: PdfZoomChangeEvent) => void,
  ): Promise<PluginListenerHandle>;

  /**
   * Listen for errors while opening or displaying a PDF.
   *
   * @since 8.0.0
   */
  addListener(eventName: 'error', listenerFunc: (event: PdfErrorEvent) => void): Promise<PluginListenerHandle>;

  /**
   * Listen for viewer close (user gesture or {@link PdfViewerPlugin.close}).
   *
   * @since 8.0.0
   */
  addListener(eventName: 'close', listenerFunc: (event: PdfCloseEvent) => void): Promise<PluginListenerHandle>;

  /**
   * Listen for taps on links inside the PDF.
   *
   * @since 8.0.0
   */
  addListener(eventName: 'linkTap', listenerFunc: (event: PdfLinkTapEvent) => void): Promise<PluginListenerHandle>;
}
