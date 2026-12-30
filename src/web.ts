import { WebPlugin } from '@capacitor/core';

import { normalizeArgbHex, parseCssHexColor } from './color-utils';
import type {
  GoToPageOptions,
  OpenPdfOptions,
  OpenPdfResult,
  PdfCurrentPageResult,
  PdfLayoutOptions,
  PdfPageCountResult,
  PdfViewerPlugin,
  PluginVersionResult,
  SetBackgroundColorOptions,
  SetZoomOptions,
  ViewerBackgroundColorResult,
} from './definitions';
import { inferSourceType, sourceToBlobUrl } from './source-utils';

/** Longhands the `background` shorthand writes; saved individually so their priorities survive a restore. */
const BACKGROUND_LONGHANDS = [
  'background-color',
  'background-image',
  'background-position',
  'background-size',
  'background-repeat',
  'background-origin',
  'background-clip',
  'background-attachment',
];

export class PdfViewerWeb extends WebPlugin implements PdfViewerPlugin {
  private host: HTMLElement | null = null;
  /** The fullscreen overlay we created; null for inline mode, whose host is the app's own element. */
  private overlay: HTMLElement | null = null;
  private frame: HTMLIFrameElement | null = null;
  private revokeUrl: (() => void) | null = null;
  private page = 1;
  private pageCount = 1;
  private openToken = 0;
  private restoreFocusTo: HTMLElement | null = null;
  private removeKeyListener: (() => void) | null = null;
  private releaseBackground: (() => void) | null = null;
  private pendingExit: Promise<void> | null = null;
  /** Normalized `#aarrggbb` of the color this plugin applied to the open viewer, or null when none was set. */
  private viewerColorArgb: string | null = null;
  /** What the viewer shows when no color was applied: the overlay default in fullscreen, the frame default inline. */
  private defaultViewerColorArgb = INLINE_DEFAULT_ARGB;
  /** Inline host element of the open viewer, or null in overlay mode. */
  private inlineHost: HTMLElement | null = null;
  /**
   * Background of the inline host captured right before this plugin first wrote it: the longhands (value and
   * priority), plus the shorthand for `var()` declarations, whose longhands read back empty.
   * Null until such a write happens, so close() leaves app-owned backgrounds alone.
   */
  private inlineHostRestore: {
    host: HTMLElement;
    shorthand: [string, string];
    declarations: [string, string, string][];
  } | null = null;

  /** Paint the host background, first saving the inline host's own declarations if this is the first write. */
  private paintHostBackground(host: HTMLElement, color: string): void {
    if (host === this.inlineHost && !this.inlineHostRestore) {
      this.inlineHostRestore = {
        host,
        shorthand: [host.style.getPropertyValue('background'), host.style.getPropertyPriority('background')],
        declarations: BACKGROUND_LONGHANDS.map((prop) => [
          prop,
          host.style.getPropertyValue(prop),
          host.style.getPropertyPriority(prop),
        ]),
      };
    }
    host.style.background = color;
  }

  /** Give the inline host its own background back. No-op when this plugin has not painted it. */
  private restoreHostBackground(): void {
    const restore = this.inlineHostRestore;
    this.inlineHostRestore = null;
    if (!restore) {
      return;
    }
    const { style } = restore.host;
    const [shorthand, shorthandPriority] = restore.shorthand;
    // A var() shorthand can't be expanded into longhands, so put its original text back instead.
    if (shorthand && restore.declarations.every(([, value]) => !value)) {
      style.setProperty('background', shorthand, shorthandPriority);
      return;
    }
    for (const [prop, value, priority] of restore.declarations) {
      if (value) {
        style.setProperty(prop, value, priority);
      } else {
        style.removeProperty(prop);
      }
    }
  }

  private rejectUnderWebView(options: OpenPdfOptions): void {
    if (options.toBack === true || options.mode === 'underWebView') {
      const message =
        'underWebView / toBack is not available on web. Use fullscreen or inline, or test on iOS/Android.';
      this.notifyListeners('error', { message });
      throw this.unavailable(message);
    }
  }

  /**
   * Open a PDF in the browser viewer (fullscreen overlay or inline host element).
   */
  async open(options: OpenPdfOptions): Promise<OpenPdfResult> {
    this.rejectUnderWebView(options);

    const mode = options.mode ?? 'fullscreen';

    if (mode === 'fullscreen' && options.nativeUi === false) {
      const message =
        'nativeUi: false with fullscreen is not supported on web. Use inline mode with elementId, or call close() from your app.';
      this.notifyListeners('error', { message });
      throw this.unavailable(message);
    }

    if (mode === 'inline' && !options.elementId) {
      const message = 'elementId is required when mode is inline';
      this.notifyListeners('error', { message });
      throw new Error(message);
    }

    const token = ++this.openToken;
    await this.closeInternal(false);
    // Let an animated close finish first, so it can't restore focus behind (or emit close after) this viewer.
    if (this.pendingExit) {
      await this.pendingExit;
    }

    const sourceType = options.sourceType ?? inferSourceType(options.source);

    try {
      const { blobUrl, revoke } = await sourceToBlobUrl(options.source, sourceType, options.headers);
      if (token !== this.openToken) {
        revoke();
        throw new Error('PDF open was superseded');
      }
      this.revokeUrl = revoke;
      this.page = Math.max(1, options.page ?? 1);
      const url = `${blobUrl}#page=${this.page}`;

      const parsedBackground = parseCssHexColor(options.backgroundColor);
      const frame = document.createElement('iframe');
      frame.title = 'PDF Viewer';
      frame.src = url;
      frame.setAttribute('type', 'application/pdf');
      Object.assign(frame.style, {
        border: '0',
        width: '100%',
        height: '100%',
        background: parsedBackground ?? DEFAULT_FRAME_BACKGROUND,
      });
      const parsedArgb = normalizeArgbHex(options.backgroundColor);

      let host: HTMLElement;
      if (mode === 'inline' && options.elementId) {
        const target = document.getElementById(options.elementId);
        if (!target) {
          revoke();
          const message = `Element not found: ${options.elementId}`;
          this.notifyListeners('error', { message });
          throw new Error(message);
        }
        target.replaceChildren();
        host = target;
        Object.assign(host.style, {
          position: host.style.position || 'relative',
          overflow: 'hidden',
        });
        this.inlineHost = host;
        this.inlineHostRestore = null;
        if (parsedBackground) {
          this.paintHostBackground(host, parsedBackground);
        }
        host.appendChild(frame);
      } else {
        host = document.createElement('div');
        host.className = OVERLAY_CLASS;
        host.setAttribute('role', 'dialog');
        host.setAttribute('aria-modal', 'true');
        host.setAttribute('aria-label', 'PDF Viewer');
        // Overlay mode on web always shows the browser chrome (nativeUi: false is rejected above).
        ensureOverlayStyles();
        if (parsedBackground) {
          host.style.background = parsedBackground;
        }
        const toolbar = document.createElement('div');
        toolbar.className = `${OVERLAY_CLASS}__toolbar`;
        const closeBtn = document.createElement('button');
        closeBtn.className = `${OVERLAY_CLASS}__close`;
        closeBtn.textContent = 'Close';
        closeBtn.type = 'button';
        closeBtn.setAttribute('aria-label', 'Close PDF viewer');
        closeBtn.onclick = () => {
          void this.close();
        };
        toolbar.appendChild(closeBtn);
        const wrap = document.createElement('div');
        wrap.className = `${OVERLAY_CLASS}__content`;
        wrap.appendChild(frame);
        host.appendChild(toolbar);
        host.appendChild(wrap);
        this.restoreFocusTo = document.activeElement instanceof HTMLElement ? document.activeElement : null;
        document.body.appendChild(host);
        animateOverlay(host, 'enter');
        this.trapOverlayKeys(host);
        this.releaseBackground = makeBackgroundInert(host);
        closeBtn.focus({ preventScroll: true });
      }

      this.host = host;
      this.overlay = mode === 'inline' ? null : host;
      this.viewerColorArgb = parsedArgb;
      this.defaultViewerColorArgb = mode === 'inline' ? INLINE_DEFAULT_ARGB : OVERLAY_DEFAULT_ARGB;
      this.frame = frame;
      this.pageCount = 1;
      const result = { pageCount: this.pageCount, page: this.page };
      this.notifyListeners('load', result);
      return result;
    } catch (error) {
      if (token !== this.openToken) {
        const superseded = new Error('PDF open was superseded');
        (superseded as Error & { cause?: unknown }).cause = error;
        throw superseded;
      }
      const message = error instanceof Error ? error.message : String(error);
      const code = (error as { code?: string }).code;
      if (code !== 'UNIMPLEMENTED') {
        this.notifyListeners('error', { message });
      }
      throw error;
    }
  }

  async close(): Promise<void> {
    this.openToken += 1;
    // Chain onto any exit still animating so every close() resolves only once the overlay is gone.
    const previous = this.pendingExit;
    const exit = this.closeInternal(true, true);
    const settled = Promise.all([previous, exit]).then(() => undefined);
    this.pendingExit = settled;
    try {
      await settled;
    } finally {
      if (this.pendingExit === settled) {
        this.pendingExit = null;
      }
    }
  }

  async goToPage(options: GoToPageOptions): Promise<void> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    this.page = Math.max(1, options.page);
    const base = this.frame.src.replace(/#.*$/, '');
    this.frame.src = `${base}#page=${this.page}`;
    this.notifyListeners('pageChange', { page: this.page, pageCount: this.pageCount });
  }

  async nextPage(): Promise<void> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    if (this.page >= this.pageCount) {
      return;
    }
    await this.goToPage({ page: this.page + 1 });
  }

  async previousPage(): Promise<void> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    if (this.page <= 1) {
      return;
    }
    await this.goToPage({ page: this.page - 1 });
  }

  async setZoom(options: SetZoomOptions): Promise<void> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    void options;
  }

  async setBackgroundColor(options: SetBackgroundColorOptions): Promise<void> {
    if (!this.frame || !this.host) {
      throw new Error('No PDF is open');
    }
    const parsed = parseCssHexColor(options.color);
    if (!parsed) {
      throw new Error('Invalid color; expected #RRGGBB or #AARRGGBB');
    }
    this.frame.style.background = parsed;
    // A hidden inline viewer leaves the app's host alone; show() paints it with the color stored here.
    if (this.overlay || this.frame.style.visibility !== 'hidden') {
      this.paintHostBackground(this.host, parsed);
    }
    this.viewerColorArgb = normalizeArgbHex(options.color);
  }

  async getViewerBackgroundColor(): Promise<ViewerBackgroundColorResult> {
    if (!this.host) {
      throw new Error('No PDF is open');
    }
    // Browsers serialize style colors as rgb()/rgba(), so report the color we stored instead of parsing it back.
    return { color: this.viewerColorArgb ?? this.defaultViewerColorArgb };
  }

  async getPageCount(): Promise<PdfPageCountResult> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    return { pageCount: this.pageCount };
  }

  async getCurrentPage(): Promise<PdfCurrentPageResult> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    return { page: this.page };
  }

  async hide(): Promise<void> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    const overlay = this.overlay;
    const target = overlay ?? this.frame;
    const hadFocus = !!overlay && overlay.contains(document.activeElement);
    target.style.visibility = 'hidden';
    // The inline host stays visible, so it must not keep showing the viewer's color.
    this.restoreHostBackground();
    // A hidden overlay must not keep the app behind it inert, nor leave focus on an invisible control.
    this.releaseBackground?.();
    this.releaseBackground = null;
    if (hadFocus && this.restoreFocusTo?.isConnected) {
      this.restoreFocusTo.focus({ preventScroll: true });
    }
  }

  async show(): Promise<void> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    const overlay = this.overlay;
    const target = overlay ?? this.frame;
    const wasHidden = target.style.visibility === 'hidden';
    target.style.visibility = 'visible';
    if (wasHidden && this.inlineHost && this.viewerColorArgb) {
      this.paintHostBackground(this.inlineHost, this.frame.style.background);
    }
    if (overlay && !this.releaseBackground) {
      // Re-enter the modal: remember where focus is now (the app may have moved it while hidden),
      // make the page inert again and move focus back into the dialog.
      const active = document.activeElement;
      if (active instanceof HTMLElement && !overlay.contains(active) && active !== document.body) {
        this.restoreFocusTo = active;
      }
      this.releaseBackground = makeBackgroundInert(overlay);
      overlay.querySelector<HTMLElement>(`.${OVERLAY_CLASS}__close`)?.focus({ preventScroll: true });
    }
  }

  async updateLayout(options: PdfLayoutOptions): Promise<void> {
    if (!this.frame) {
      throw new Error('No PDF is open');
    }
    void options;
    throw this.unavailable('updateLayout is only supported on iOS and Android for underWebView / toBack mode.');
  }

  async getPluginVersion(): Promise<PluginVersionResult> {
    return { version: 'web' };
  }

  private trapOverlayKeys(host: HTMLElement): void {
    const onKeyDown = (event: KeyboardEvent) => {
      if (this.host !== host || host.style.visibility === 'hidden') {
        return;
      }
      if (event.key === 'Escape') {
        event.preventDefault();
        event.stopPropagation();
        void this.close();
      }
    };
    document.addEventListener('keydown', onKeyDown, true);
    this.removeKeyListener = () => document.removeEventListener('keydown', onKeyDown, true);
  }

  private async closeInternal(emit: boolean, animate = false): Promise<void> {
    this.removeKeyListener?.();
    this.removeKeyListener = null;
    this.releaseBackground?.();
    this.releaseBackground = null;
    const overlay = this.overlay;
    const frame = this.frame;
    const host = this.host;
    const restoreFocusTo = this.restoreFocusTo;
    this.frame = null;
    this.host = null;
    this.overlay = null;
    this.restoreFocusTo = null;
    const revoke = this.revokeUrl;
    this.revokeUrl = null;
    this.inlineHost = null;
    this.viewerColorArgb = null;
    this.defaultViewerColorArgb = INLINE_DEFAULT_ARGB;

    if (overlay) {
      if (animate) {
        overlay.style.pointerEvents = 'none';
        await animateOverlay(overlay, 'exit');
      }
      // Only hand focus back when the outgoing overlay still owns it. If the app moved focus elsewhere
      // (e.g. after hide()), leave it where the app put it.
      const active = document.activeElement;
      const overlayOwnsFocus = !active || active === document.body || overlay.contains(active);
      overlay.remove();
      if (overlayOwnsFocus && restoreFocusTo?.isConnected) {
        restoreFocusTo.focus({ preventScroll: true });
      }
    } else {
      frame?.remove();
      host?.replaceChildren();
      this.restoreHostBackground();
    }
    revoke?.();
    if (emit) {
      this.notifyListeners('close', {});
    }
  }
}

/**
 * Make every other top-level body child inert while the modal overlay is open, so Tab / Shift+Tab and
 * assistive tech stay inside the dialog (close button + PDF frame). Returns a function that restores
 * only the elements this call changed.
 */
function makeBackgroundInert(overlay: HTMLElement): () => void {
  const changed: Element[] = [];
  Array.from(document.body.children).forEach((child) => {
    if (child === overlay || child.hasAttribute('inert') || child.tagName === 'SCRIPT' || child.tagName === 'STYLE') {
      return;
    }
    child.setAttribute('inert', '');
    changed.push(child);
  });
  return () => changed.forEach((child) => child.removeAttribute('inert'));
}

const OVERLAY_CLASS = 'capgo-pdf-viewer-overlay';
/** Frame background when no `backgroundColor` is set. */
const DEFAULT_FRAME_BACKGROUND = '#111';
/** `DEFAULT_FRAME_BACKGROUND` as `#aarrggbb`. */
const INLINE_DEFAULT_ARGB = '#ff111111';
/** `rgba(0, 0, 0, 0.92)` from the overlay CSS, as `#aarrggbb`. */
const OVERLAY_DEFAULT_ARGB = '#eb000000';
const OVERLAY_STYLE_ID = 'capgo-pdf-viewer-overlay-styles';
const EASE_OUT = 'cubic-bezier(0.23, 1, 0.32, 1)';

const OVERLAY_CSS = `
.${OVERLAY_CLASS} {
  position: fixed;
  inset: 0;
  height: 100vh;
  height: 100dvh;
  z-index: 2147483646;
  display: flex;
  flex-direction: column;
  background: rgba(0, 0, 0, 0.92);
  color: #fff;
}
.${OVERLAY_CLASS}__toolbar {
  display: flex;
  justify-content: flex-end;
  gap: 8px;
  padding: max(8px, env(safe-area-inset-top)) max(8px, env(safe-area-inset-right)) 8px
    max(8px, env(safe-area-inset-left));
}
.${OVERLAY_CLASS}__content {
  flex: 1;
  min-height: 0;
  padding: 0 env(safe-area-inset-right) env(safe-area-inset-bottom) env(safe-area-inset-left);
  overscroll-behavior: contain;
}
.${OVERLAY_CLASS}__close {
  appearance: none;
  display: inline-flex;
  align-items: center;
  justify-content: center;
  min-width: 44px;
  min-height: 44px;
  margin: 0;
  padding: 0 16px;
  border: 1px solid rgba(255, 255, 255, 0.32);
  border-radius: 22px;
  background: rgba(28, 28, 30, 0.88);
  color: #fff;
  font: 600 15px/1 -apple-system, BlinkMacSystemFont, 'Segoe UI', Roboto, sans-serif;
  cursor: pointer;
  touch-action: manipulation;
  user-select: none;
  -webkit-user-select: none;
  -webkit-touch-callout: none;
  -webkit-tap-highlight-color: transparent;
  transition:
    transform 120ms ${EASE_OUT},
    background-color 120ms ${EASE_OUT};
}
@media (hover: hover) and (pointer: fine) {
  .${OVERLAY_CLASS}__close:hover {
    background: rgba(48, 48, 52, 0.92);
  }
}
.${OVERLAY_CLASS}__close:active {
  transform: scale(0.97);
  background: rgba(64, 64, 68, 0.96);
}
.${OVERLAY_CLASS}__close:focus-visible {
  outline: 2px solid #fff;
  outline-offset: 2px;
}
@media (prefers-reduced-motion: reduce) {
  .${OVERLAY_CLASS}__close {
    transition: background-color 120ms linear;
  }
  .${OVERLAY_CLASS}__close:active {
    transform: none;
  }
}
`;

function ensureOverlayStyles(): void {
  if (document.getElementById(OVERLAY_STYLE_ID)) {
    return;
  }
  const style = document.createElement('style');
  style.id = OVERLAY_STYLE_ID;
  style.textContent = OVERLAY_CSS;
  document.head.appendChild(style);
}

function prefersReducedMotion(): boolean {
  return typeof window.matchMedia === 'function' && window.matchMedia('(prefers-reduced-motion: reduce)').matches;
}

/**
 * Fade + lift the overlay in or out. Uses the Web Animations API so the exit can be awaited and an
 * in-flight enter is retargeted (not restarted) when the viewer closes mid-animation. Reduced motion
 * keeps a short opacity fade only. Resolves immediately where WAAPI is unavailable.
 */
function animateOverlay(overlay: HTMLElement, direction: 'enter' | 'exit'): Promise<void> {
  if (typeof overlay.animate !== 'function') {
    return Promise.resolve();
  }
  const reduced = prefersReducedMotion();
  const content = Array.from(overlay.children) as HTMLElement[];
  const enter = direction === 'enter';
  const duration = reduced ? (enter ? 150 : 100) : enter ? 260 : 180;
  const timing: KeyframeAnimationOptions = { duration, easing: EASE_OUT, fill: 'both' };

  // Read the in-flight values before cancelling so a close during the enter retargets without a jump.
  const fromOpacity = enter ? 0 : getComputedOpacity(overlay);
  const fromTransforms = content.map((child) => {
    const current = getComputedStyle(child).transform;
    return enter ? 'translateY(12px) scale(0.98)' : current && current !== 'none' ? current : 'none';
  });
  overlay.getAnimations?.().forEach((animation) => animation.cancel());
  content.forEach((child) => child.getAnimations?.().forEach((animation) => animation.cancel()));

  const animations: Animation[] = [overlay.animate([{ opacity: fromOpacity }, { opacity: enter ? 1 : 0 }], timing)];
  if (!reduced) {
    content.forEach((child, index) => {
      const to = enter ? 'none' : 'translateY(8px) scale(0.98)';
      animations.push(child.animate([{ transform: fromTransforms[index] }, { transform: to }], timing));
    });
  }
  // cancel() rejects `finished`; mark it handled so an interrupted animation never surfaces as an error.
  animations.forEach((animation) => animation.finished.catch(() => undefined));
  if (enter) {
    animations.forEach((animation) => {
      animation.onfinish = () => animation.cancel();
    });
    return Promise.resolve();
  }
  return Promise.all(animations.map((animation) => animation.finished)).then(
    () => undefined,
    () => undefined,
  );
}

function getComputedOpacity(element: HTMLElement): number {
  const value = Number.parseFloat(getComputedStyle(element).opacity);
  return Number.isFinite(value) ? value : 1;
}
