import { afterEach, describe, expect, it } from 'bun:test';

import { mockFetch } from './test-fetch';
import { SAMPLE_PDF_BASE64 } from './test-fixtures';
import { PdfViewerWeb } from './web';

describe('PdfViewerWeb', () => {
  const viewer = new PdfViewerWeb();

  afterEach(async () => {
    await viewer.close();
    document.body.replaceChildren();
  });

  it('returns the web implementation marker', async () => {
    await expect(viewer.getPluginVersion()).resolves.toEqual({ version: 'web' });
  });

  it('requires elementId for inline mode', async () => {
    await expect(viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'inline' })).rejects.toThrow(
      'elementId is required when mode is inline',
    );
  });

  it('rejects underWebView on web', async () => {
    await expect(
      viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'underWebView' }),
    ).rejects.toThrow(/not available on web/i);
  });

  it('rejects toBack on web', async () => {
    await expect(viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', toBack: true })).rejects.toThrow(
      /not available on web/i,
    );
  });

  it('rejects fullscreen with nativeUi false on web', async () => {
    await expect(
      viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen', nativeUi: false }),
    ).rejects.toThrow(/not supported on web/i);
  });

  it('keeps the current viewer when rejecting fullscreen with nativeUi false', async () => {
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
    });
    const frameBefore = document.querySelector('iframe[title="PDF Viewer"]');
    expect(frameBefore).not.toBeNull();
    await expect(
      viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen', nativeUi: false }),
    ).rejects.toThrow(/not supported on web/i);
    expect(document.querySelector('iframe[title="PDF Viewer"]')).toBe(frameBefore);
  });

  it('renders an accessible fullscreen overlay and moves focus into it', async () => {
    const trigger = document.createElement('button');
    document.body.appendChild(trigger);
    trigger.focus();
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    const dialog = document.querySelector('[role="dialog"]');
    expect(dialog?.getAttribute('aria-modal')).toBe('true');
    const closeBtn = document.querySelector('button[aria-label="Close PDF viewer"]');
    expect(closeBtn).not.toBeNull();
    expect(document.activeElement).toBe(closeBtn);
    await viewer.close();
    expect(document.querySelector('[role="dialog"]')).toBeNull();
    expect(document.activeElement).toBe(trigger);
  });

  it('closes the fullscreen overlay on Escape', async () => {
    let closed = 0;
    const handle = await viewer.addListener('close', () => {
      closed += 1;
    });
    try {
      await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
      document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
      await new Promise((resolve) => setTimeout(resolve, 400));
      expect(document.querySelector('iframe[title="PDF Viewer"]')).toBeNull();
      expect(closed).toBe(1);
    } finally {
      await handle.remove();
    }
  });

  it('makes the page behind the overlay inert and restores it on close', async () => {
    const background = document.createElement('main');
    const alreadyInert = document.createElement('aside');
    alreadyInert.setAttribute('inert', '');
    document.body.append(background, alreadyInert);
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    expect(background.hasAttribute('inert')).toBe(true);
    expect(document.querySelector('[role="dialog"]')?.hasAttribute('inert')).toBe(false);
    await viewer.close();
    expect(background.hasAttribute('inert')).toBe(false);
    expect(alreadyInert.hasAttribute('inert')).toBe(true);
  });

  it('releases background inertness while the overlay is hidden', async () => {
    const background = document.createElement('main');
    document.body.appendChild(background);
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    expect(background.hasAttribute('inert')).toBe(true);
    await viewer.hide();
    expect(background.hasAttribute('inert')).toBe(false);
    await viewer.show();
    expect(background.hasAttribute('inert')).toBe(true);
    await viewer.close();
    expect(background.hasAttribute('inert')).toBe(false);
  });

  it('never makes the page inert for an inline viewer hosted by a direct body child', async () => {
    const target = document.createElement('div');
    target.id = 'inline-pdf';
    const sibling = document.createElement('main');
    document.body.append(target, sibling);
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'inline', elementId: 'inline-pdf' });
    await viewer.hide();
    await viewer.show();
    expect(sibling.hasAttribute('inert')).toBe(false);
    expect(document.querySelector('[role="dialog"]')).toBeNull();
    await viewer.close();
    expect(target.isConnected).toBe(true);
    expect(sibling.hasAttribute('inert')).toBe(false);
  });

  it('moves focus out on hide and back into the dialog on show', async () => {
    const trigger = document.createElement('button');
    const other = document.createElement('button');
    document.body.append(trigger, other);
    trigger.focus();
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    const closeBtn = document.querySelector('button[aria-label="Close PDF viewer"]');
    expect(document.activeElement).toBe(closeBtn);
    await viewer.hide();
    expect(document.activeElement).toBe(trigger);
    other.focus();
    await viewer.show();
    expect(document.activeElement).toBe(closeBtn);
    await viewer.close();
    expect(document.activeElement).toBe(other);
  });

  it('leaves app focus alone when closing a hidden viewer', async () => {
    const trigger = document.createElement('button');
    const other = document.createElement('button');
    document.body.append(trigger, other);
    trigger.focus();
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    await viewer.hide();
    other.focus();
    await viewer.close();
    expect(document.activeElement).toBe(other);
  });

  it('restores focus to the opener when the visible viewer closes', async () => {
    const trigger = document.createElement('button');
    document.body.appendChild(trigger);
    trigger.focus();
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    await viewer.close();
    expect(document.activeElement).toBe(trigger);
  });

  it('resolves a concurrent close only after the overlay is removed', async () => {
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    const first = viewer.close();
    await viewer.close();
    expect(document.querySelector('[role="dialog"]')).toBeNull();
    await first;
  });

  it('finishes a pending close before a new open captures focus', async () => {
    const trigger = document.createElement('button');
    document.body.appendChild(trigger);
    trigger.focus();
    const events: string[] = [];
    const onClose = await viewer.addListener('close', () => events.push('close'));
    const onLoad = await viewer.addListener('load', () => events.push('load'));
    try {
      await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
      events.length = 0;
      const closing = viewer.close();
      await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
      await closing;
      expect(events).toEqual(['close', 'load']);
      expect(document.querySelectorAll('[role="dialog"]').length).toBe(1);
      expect(document.activeElement).toBe(document.querySelector('button[aria-label="Close PDF viewer"]'));
      await viewer.close();
      expect(document.activeElement).toBe(trigger);
    } finally {
      await onClose.remove();
      await onLoad.remove();
    }
  });

  it('ignores Escape while the overlay is hidden', async () => {
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    await viewer.hide();
    document.dispatchEvent(new KeyboardEvent('keydown', { key: 'Escape', bubbles: true }));
    await new Promise((resolve) => setTimeout(resolve, 50));
    expect(document.querySelector('iframe[title="PDF Viewer"]')).not.toBeNull();
  });

  it('opens url sources with forwarded headers', async () => {
    const pdfBytes = Uint8Array.from(atob(SAMPLE_PDF_BASE64), (char) => char.charCodeAt(0));
    const originalFetch = globalThis.fetch;
    let seenHeaders: HeadersInit | undefined;
    globalThis.fetch = mockFetch(async (_input, init) => {
      seenHeaders = init?.headers;
      return new Response(pdfBytes, { status: 200, headers: { 'Content-Type': 'application/pdf' } });
    });
    try {
      await viewer.open({
        source: 'https://example.com/doc.pdf',
        sourceType: 'url',
        headers: { Authorization: 'Bearer test' },
        mode: 'fullscreen',
      });
      expect(seenHeaders).toEqual({ Authorization: 'Bearer test' });
      expect(document.querySelector('iframe[title="PDF Viewer"]')).not.toBeNull();
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('rejects failed url downloads', async () => {
    const originalFetch = globalThis.fetch;
    globalThis.fetch = mockFetch(async () => new Response('', { status: 404 }));
    try {
      await expect(
        viewer.open({ source: 'https://example.com/missing.pdf', sourceType: 'url', mode: 'fullscreen' }),
      ).rejects.toThrow('Failed to download PDF (404)');
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('revokes blob urls after closing url sources', async () => {
    const revoked: string[] = [];
    const originalCreate = URL.createObjectURL.bind(URL);
    const originalRevoke = URL.revokeObjectURL.bind(URL);
    const originalFetch = globalThis.fetch;
    URL.createObjectURL = () => 'blob:test-revoke';
    URL.revokeObjectURL = (url) => {
      revoked.push(url);
      originalRevoke(url);
    };
    globalThis.fetch = mockFetch(async () => new Response(new Uint8Array([1, 2, 3]), { status: 200 }));
    try {
      await viewer.open({
        source: 'https://example.com/a.pdf',
        sourceType: 'url',
        mode: 'fullscreen',
      });
      await viewer.close();
      expect(revoked).toContain('blob:test-revoke');
    } finally {
      globalThis.fetch = originalFetch;
      URL.createObjectURL = originalCreate;
      URL.revokeObjectURL = originalRevoke;
    }
  });

  it('opens fullscreen base64 PDFs and closes cleanly', async () => {
    const result = await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
    });
    expect(result.page).toBe(1);
    expect(result.pageCount).toBeGreaterThanOrEqual(1);
    expect(document.querySelector('iframe[title="PDF Viewer"]')).not.toBeNull();
    await viewer.close();
    expect(document.querySelector('iframe[title="PDF Viewer"]')).toBeNull();
  });

  it('rejects goToPage when no document is open', async () => {
    await expect(viewer.goToPage({ page: 1 })).rejects.toThrow('No PDF is open');
  });

  it('updates iframe hash on goToPage', async () => {
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
      page: 1,
    });
    await viewer.goToPage({ page: 2 });
    const frame = document.querySelector('iframe[title="PDF Viewer"]') as HTMLIFrameElement;
    expect(frame.src).toContain('#page=2');
  });

  it('nextPage is a no-op when page is at or beyond pageCount', async () => {
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
      page: 1,
    });
    const { pageCount } = await viewer.getPageCount();
    await viewer.goToPage({ page: pageCount + 5 });
    const frame = document.querySelector('iframe[title="PDF Viewer"]') as HTMLIFrameElement;
    expect(frame.src).toContain(`#page=${pageCount + 5}`);
    await viewer.nextPage();
    expect(frame.src).toContain(`#page=${pageCount + 5}`);
  });

  it('rejects nextPage when no document is open', async () => {
    await expect(viewer.nextPage()).rejects.toThrow('No PDF is open');
  });

  it('previousPage is a no-op on page 1', async () => {
    const pageChanges: unknown[] = [];
    await viewer.addListener('pageChange', (event) => {
      pageChanges.push(event);
    });
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
      page: 1,
    });
    const frame = document.querySelector('iframe[title="PDF Viewer"]') as HTMLIFrameElement;
    expect(frame.src).toContain('#page=1');
    const countAfterOpen = pageChanges.length;
    await viewer.previousPage();
    expect(frame.src).toContain('#page=1');
    expect(pageChanges.length).toBe(countAfterOpen);
  });

  it('rejects previousPage when no document is open', async () => {
    await expect(viewer.previousPage()).rejects.toThrow('No PDF is open');
  });

  it('does not emit error when a superseded url download fails', async () => {
    const racingViewer = new PdfViewerWeb();
    const errorEvents: { message: string }[] = [];
    await racingViewer.addListener('error', (event) => {
      errorEvents.push(event);
    });
    const originalFetch = globalThis.fetch;
    let rejectSlow: ((reason?: unknown) => void) | undefined;
    globalThis.fetch = mockFetch((input) => {
      if (String(input).includes('slow.pdf')) {
        return new Promise<Response>((_resolve, reject) => {
          rejectSlow = reject;
        });
      }
      return Promise.resolve(new Response(new Uint8Array([1, 2, 3]), { status: 200 }));
    });
    try {
      const slow = racingViewer.open({
        source: 'https://example.com/slow.pdf',
        sourceType: 'url',
        mode: 'fullscreen',
      });
      await racingViewer.open({
        source: SAMPLE_PDF_BASE64,
        sourceType: 'base64',
        mode: 'fullscreen',
      });
      rejectSlow?.(new Error('Failed to download PDF (503)'));
      await expect(slow).rejects.toThrow('PDF open was superseded');
      expect(errorEvents).toHaveLength(0);
      await racingViewer.close();
    } finally {
      globalThis.fetch = originalFetch;
    }
  });

  it('resolves setZoom without throwing on web', async () => {
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
    });
    await expect(viewer.setZoom({ scale: 1.5 })).resolves.toBeUndefined();
  });

  it('applies backgroundColor on open and setBackgroundColor while open', async () => {
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
      backgroundColor: '#223344',
    });
    const frame = document.querySelector('iframe[title="PDF Viewer"]') as HTMLIFrameElement;
    const host = frame.parentElement?.parentElement ?? frame.parentElement;
    expect(frame.style.background).toBe('transparent');
    expect(host?.style.background).toBe('#223344');
    await viewer.setBackgroundColor({ color: '#aabbcc' });
    expect(frame.style.background).toBe('transparent');
    expect(host?.style.background).toBe('#aabbcc');
  });

  for (const mode of ['inline', 'fullscreen'] as const) {
    it(`paints translucent colors once in ${mode} mode on open and update`, async () => {
      const host = document.createElement('div');
      host.id = 'inline-alpha';
      document.body.appendChild(host);
      const options = { source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode, elementId: host.id } as const;
      const checkColor = async () => {
        const layer =
          mode === 'inline' ? host.querySelector('div') : document.querySelector<HTMLElement>('[role="dialog"]');
        expect(layer?.style.background).toBe('#00000080');
        expect(document.querySelector('iframe')?.style.background).toBe('transparent');
        await expect(viewer.getViewerBackgroundColor()).resolves.toEqual({ color: '#80000000' });
      };
      await viewer.open({ ...options, backgroundColor: '#80000000' });
      await checkColor();
      await viewer.close();
      await viewer.open(options);
      await viewer.setBackgroundColor({ color: '#80000000' });
      await checkColor();
    });
  }

  it('restores inline position and priority unless the application replaces them', async () => {
    const host = document.createElement('div');
    host.id = 'inline-position';
    document.body.appendChild(host);
    const options = { source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'inline', elementId: host.id } as const;
    host.style.setProperty('position', 'static', 'important');
    await viewer.open(options);
    expect(host.style.position).toBe('relative');
    await viewer.close();
    expect(host.style.position).toBe('static');
    expect(host.style.getPropertyPriority('position')).toBe('important');
    await viewer.open(options);
    host.style.position = 'absolute';
    await viewer.close();
    expect(host.style.position).toBe('absolute');
  });

  it('rejects invalid setBackgroundColor values', async () => {
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
    });
    await expect(viewer.setBackgroundColor({ color: 'nope' })).rejects.toThrow(/Invalid color/i);
  });

  it('keeps the default frame color and leaves the inline host unpainted when backgroundColor is omitted', async () => {
    const host = document.createElement('div');
    host.id = 'inline-host-test';
    document.body.appendChild(host);
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'inline',
      elementId: 'inline-host-test',
    });
    const frame = document.querySelector('iframe[title="PDF Viewer"]') as HTMLIFrameElement;
    expect(frame.style.background).toBe('#111');
    expect(host.style.background).toBe('');
  });

  it('reads back the applied color as #aarrggbb and the fullscreen default otherwise', async () => {
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'fullscreen',
      backgroundColor: '#223344',
    });
    await expect(viewer.getViewerBackgroundColor()).resolves.toEqual({ color: '#ff223344' });
    await viewer.setBackgroundColor({ color: '#80AABBCC' });
    await expect(viewer.getViewerBackgroundColor()).resolves.toEqual({ color: '#80aabbcc' });
    await viewer.close();
    await viewer.open({ source: SAMPLE_PDF_BASE64, sourceType: 'base64', mode: 'fullscreen' });
    await expect(viewer.getViewerBackgroundColor()).resolves.toEqual({ color: '#eb000000' });
  });

  it('restores the inline host background on close', async () => {
    const host = document.createElement('div');
    host.id = 'inline-host-restore';
    host.style.background = 'rgb(1, 2, 3)';
    document.body.appendChild(host);
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'inline',
      elementId: 'inline-host-restore',
      backgroundColor: '#223344',
    });
    await viewer.setBackgroundColor({ color: '#aabbcc' });
    await viewer.close();
    expect(host.style.background).toBe('rgb(1, 2, 3)');
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'inline',
      elementId: 'inline-host-restore',
    });
    expect(host.style.background).toBe('rgb(1, 2, 3)');
    await expect(viewer.getViewerBackgroundColor()).resolves.toEqual({ color: '#ff111111' });
  });

  it('leaves an app background set before any plugin write untouched on close', async () => {
    const host = document.createElement('div');
    host.id = 'inline-host-app-owned';
    document.body.appendChild(host);
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'inline',
      elementId: 'inline-host-app-owned',
    });
    host.style.backgroundColor = 'rgb(4, 5, 6)';
    await viewer.close();
    expect(host.style.backgroundColor).toBe('rgb(4, 5, 6)');
  });

  it('captures the host background right before the first plugin write and keeps its priority', async () => {
    const host = document.createElement('div');
    host.id = 'inline-host-priority';
    document.body.appendChild(host);
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'inline',
      elementId: 'inline-host-priority',
    });
    host.style.setProperty('background-color', 'rgb(7, 8, 9)', 'important');
    await viewer.setBackgroundColor({ color: '#aabbcc' });
    await viewer.close();
    expect(host.style.getPropertyValue('background-color')).toBe('rgb(7, 8, 9)');
    expect(host.style.getPropertyPriority('background-color')).toBe('important');
  });

  it.each([
    'background: var(--surface); background-size: cover',
    'background-position-x: 25%',
    'background: var(--surface)',
    'background: var(--surface) !important',
  ])('leaves inline declarations untouched throughout the viewer lifecycle: %s', async (css) => {
    const host = document.createElement('div');
    host.id = 'inline-host-var';
    host.style.cssText = '--surface: linear-gradient(yellow, blue) #102030; ' + css;
    document.body.appendChild(host);
    const declarations = () =>
      ['--surface', 'background', 'background-size', 'background-position-x'].map((property) => [
        host.style.getPropertyValue(property),
        host.style.getPropertyPriority(property),
      ]);
    const original = declarations();
    await viewer.open({
      source: SAMPLE_PDF_BASE64,
      sourceType: 'base64',
      mode: 'inline',
      elementId: host.id,
      backgroundColor: '#223344',
    });
    expect(declarations()).toEqual(original);
    await viewer.setBackgroundColor({ color: '#aabbcc' });
    expect(declarations()).toEqual(original);
    await viewer.hide();
    expect(declarations()).toEqual(original);
    await viewer.show();
    expect(declarations()).toEqual(original);
    await viewer.close();
    expect(declarations()).toEqual(original);
    expect(host.childElementCount).toBe(0);
  });

  describe('inline host background while hidden', () => {
    const openInline = async (backgroundColor?: string) => {
      const host = document.createElement('div');
      host.id = 'inline-host-hidden';
      host.style.background = 'rgb(1, 2, 3)';
      document.body.appendChild(host);
      await viewer.open({
        source: SAMPLE_PDF_BASE64,
        sourceType: 'base64',
        mode: 'inline',
        elementId: 'inline-host-hidden',
        backgroundColor,
      });
      return host;
    };

    const backdrop = (host: HTMLElement) => (host.firstElementChild as HTMLElement).style;

    it('hides and shows the viewer backdrop without repainting the host', async () => {
      const host = await openInline('#223344');
      expect(backdrop(host).background).toBe('#223344');
      await viewer.hide();
      expect(host.style.background).toBe('rgb(1, 2, 3)');
      await viewer.show();
      expect(backdrop(host).background).toBe('#223344');
      await viewer.close();
      expect(host.style.background).toBe('rgb(1, 2, 3)');
    });

    it('keeps the updated backdrop hidden until show', async () => {
      const host = await openInline('#223344');
      await viewer.hide();
      expect(backdrop(host).visibility).toBe('hidden');
      await viewer.setBackgroundColor({ color: '#aabbcc' });
      expect(host.style.background).toBe('rgb(1, 2, 3)');
      await expect(viewer.getViewerBackgroundColor()).resolves.toEqual({ color: '#ffaabbcc' });
      await viewer.show();
      expect(backdrop(host).visibility).toBe('visible');
      expect(backdrop(host).background).toBe('#aabbcc');
      await viewer.close();
      expect(host.style.background).toBe('rgb(1, 2, 3)');
    });

    it('keeps a background the app sets while hidden when closing hidden or after show', async () => {
      const host = await openInline('#223344');
      await viewer.hide();
      host.style.background = 'rgb(4, 5, 6)';
      await viewer.show();
      expect(backdrop(host).background).toBe('#223344');
      await viewer.hide();
      expect(host.style.background).toBe('rgb(4, 5, 6)');
      await viewer.close();
      expect(host.style.background).toBe('rgb(4, 5, 6)');
    });

    it('never paints the host across hide and show when no color was set', async () => {
      const host = await openInline();
      await viewer.hide();
      await viewer.show();
      expect(host.style.background).toBe('rgb(1, 2, 3)');
    });
  });
});
