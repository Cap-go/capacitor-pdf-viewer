import { afterEach, beforeEach, describe, expect, mock, test } from 'bun:test';

const clientStart = mock(async (): Promise<void> => undefined);
const clientStop = mock(async (): Promise<void> => undefined);
const clientSendCommand = mock(async (command: string, payload?: Record<string, string>) => ({
  result: { ok: true, command, payload },
}));
const clientRequestKeyFrame = mock((): void => undefined);

const viewMount = mock(async () => 'same-layer' as const);
const viewUnmount = mock(async (): Promise<void> => undefined);
const viewSetVisible = mock(async (): Promise<void> => undefined);
const viewSyncGeometry = mock(async (): Promise<void> => undefined);

const capturedClientCalls: { canvas: HTMLCanvasElement; options: Record<string, unknown> }[] = [];
const capturedViewCalls: { element: HTMLElement; options: Record<string, unknown> }[] = [];

let platform = 'ios';
mock.module('@capacitor/core', () => ({ Capacitor: { getPlatform: () => platform } }));

mock.module('@capgo/capacitor-native-surface', () => ({
  NativeSurfaceClient: class MockNativeSurfaceClient {
    public readonly surfaceId: string;
    constructor(canvas: HTMLCanvasElement, options: Record<string, unknown>) {
      this.surfaceId = String(options.surfaceId ?? 'mock');
      capturedClientCalls.push({ canvas, options });
    }
    start = clientStart;
    stop = clientStop;
    sendCommand = clientSendCommand;
    requestKeyFrame = clientRequestKeyFrame;
  },
  NativeViewController: class MockNativeViewController {
    public readonly surfaceId: string;
    constructor(element: HTMLElement, options: Record<string, unknown>) {
      this.surfaceId = String(options.surfaceId ?? 'mock');
      capturedViewCalls.push({ element, options });
    }
    mount = viewMount;
    unmount = viewUnmount;
    setVisible = viewSetVisible;
    syncGeometry = viewSyncGeometry;
  },
}));

const { PdfViewerSurface } = await import('./native-surface');

describe('PdfViewerSurface', () => {
  beforeEach(() => {
    capturedClientCalls.length = 0;
    capturedViewCalls.length = 0;
    clientStart.mockClear();
    clientStop.mockClear();
    clientSendCommand.mockClear();
    clientRequestKeyFrame.mockClear();
    viewMount.mockClear();
    viewUnmount.mockClear();
    viewSetVisible.mockClear();
    viewSyncGeometry.mockClear();
  });

  afterEach(() => {
    document.body.innerHTML = '';
  });

  test('starts Mode A canvas stream with pdf-viewer producer and forwards commands', async () => {
    const canvas = document.createElement('canvas');
    document.body.appendChild(canvas);

    const surface = new PdfViewerSurface(canvas, {
      mode: 'canvas',
      surfaceId: 'pdf-a',
      source: 'https://example.com/sample.pdf',
      headers: { Authorization: 'Bearer token' },
      page: 2,
      zoom: 1.5,
    });

    await surface.start();

    expect(clientStart).toHaveBeenCalledTimes(1);
    expect(capturedClientCalls).toHaveLength(1);
    expect(capturedClientCalls[0].canvas).toBe(canvas);
    expect(capturedClientCalls[0].options.producer).toBe('pdf-viewer');
    expect(capturedClientCalls[0].options.surfaceId).toBe('pdf-a');
    expect(capturedClientCalls[0].options.options).toEqual({
      source: 'https://example.com/sample.pdf',
      headers: JSON.stringify({ Authorization: 'Bearer token' }),
      page: '2',
      zoom: '1.5',
    });

    await surface.setPage(3);
    expect(clientSendCommand).toHaveBeenCalledWith('setPage', { page: '3' });

    await surface.nextPage();
    expect(clientSendCommand).toHaveBeenCalledWith('nextPage', undefined);

    await surface.prevPage();
    expect(clientSendCommand).toHaveBeenCalledWith('prevPage', undefined);

    await surface.setZoom(2.25);
    expect(clientSendCommand).toHaveBeenCalledWith('setZoom', { zoom: '2.25', scale: '2.25' });

    await surface.load({
      source: 'data:application/pdf;base64,JVBERi0xLjQ=',
      sourceType: 'base64',
      page: 1,
      zoom: 1,
    });
    expect(clientSendCommand).toHaveBeenCalledWith('load', {
      source: 'data:application/pdf;base64,JVBERi0xLjQ=',
      sourceType: 'base64',
      page: '1',
      zoom: '1',
    });

    await surface.load('/tmp/local.pdf');
    expect(clientSendCommand).toHaveBeenCalledWith('load', {
      source: '/tmp/local.pdf',
    });

    surface.requestKeyFrame();
    expect(clientRequestKeyFrame).toHaveBeenCalledTimes(1);

    await surface.stop();
    expect(clientStop).toHaveBeenCalledTimes(1);
  });

  test('turns decoder auto-resize off on Android only', async () => {
    const canvas = document.createElement('canvas');
    document.body.appendChild(canvas);
    try {
      platform = 'android';
      await new PdfViewerSurface(canvas, { mode: 'canvas', source: 'a.pdf', autoResize: true }).start();
      platform = 'ios';
      await new PdfViewerSurface(canvas, { mode: 'canvas', source: 'a.pdf', autoResize: true }).start();
    } finally {
      platform = 'ios';
    }
    expect(capturedClientCalls.map((call) => call.options.autoResize)).toEqual([false, true]);
  });

  test('releases a failed start so it can be retried', async () => {
    const container = document.createElement('div');
    document.body.appendChild(container);
    const failure = new Error('encoder unavailable');

    clientStart.mockImplementationOnce(async () => {
      throw failure;
    });
    const canvasSurface = new PdfViewerSurface(container);
    expect(await canvasSurface.start().catch((error: unknown) => error)).toBe(failure);
    expect(clientStop).toHaveBeenCalledTimes(1);
    expect(container.querySelector('canvas')).toBeNull();
    await canvasSurface.start();
    expect(clientStart).toHaveBeenCalledTimes(2);
    expect(container.querySelectorAll('canvas')).toHaveLength(1);
    await canvasSurface.stop();

    viewMount.mockImplementationOnce(async () => {
      throw failure;
    });
    const viewSurface = new PdfViewerSurface(container, { mode: 'same-layer' });
    expect(await viewSurface.start().catch((error: unknown) => error)).toBe(failure);
    expect(viewUnmount).toHaveBeenCalledTimes(1);
    await viewSurface.start();
    expect(viewMount).toHaveBeenCalledTimes(2);
    await viewSurface.stop();
  });

  test('letterboxes the canvas it creates in a container', async () => {
    const container = document.createElement('div');
    document.body.appendChild(container);
    const surface = new PdfViewerSurface(container, { source: 'https://example.com/sample.pdf' });

    await surface.start();

    expect(container.querySelector('canvas')?.style.objectFit).toBe('contain');
    await surface.stop();
  });

  test('stop waits for a pending start before releasing it', async () => {
    const container = document.createElement('div');
    document.body.appendChild(container);
    const calls: string[] = [];
    let finishStart = (): void => undefined;
    clientStart.mockImplementationOnce(async () => {
      await new Promise<void>((resolve) => {
        finishStart = resolve;
      });
      calls.push('started');
    });
    clientStop.mockImplementationOnce(async () => {
      calls.push('stopped');
    });

    const surface = new PdfViewerSurface(container);
    const started = surface.start();
    // Commands sent right after start() still reach the client.
    await surface.sendCommand('redraw');
    expect(clientSendCommand).toHaveBeenCalledTimes(1);

    const stopped = surface.stop();
    const restarted = surface.start();
    await new Promise((resolve) => setTimeout(resolve, 0));
    expect(clientStop).not.toHaveBeenCalled();

    finishStart();
    await Promise.all([started, stopped, restarted]);
    expect(calls).toEqual(['started', 'stopped']);
    expect(clientStart).toHaveBeenCalledTimes(2);
    expect(container.querySelectorAll('canvas')).toHaveLength(1);

    await surface.stop();
    expect(container.querySelector('canvas')).toBeNull();
  });

  test('replaces a transferred caller canvas on restart and restores it on stop', async () => {
    const container = document.createElement('div');
    const canvas = document.createElement('canvas');
    canvas.id = 'pdf';
    container.appendChild(canvas);
    document.body.appendChild(container);

    const surface = new PdfViewerSurface(canvas);
    await surface.start();
    expect(capturedClientCalls[0].canvas).toBe(canvas);
    // Browsers throw when a canvas is resized after transferControlToOffscreen().
    Object.defineProperty(canvas, 'width', {
      get: () => 300,
      set: () => {
        throw new Error('InvalidStateError');
      },
    });
    await surface.stop();
    expect(container.firstChild).toBe(canvas);

    await surface.start();
    const replacement = capturedClientCalls[1].canvas;
    expect(replacement).not.toBe(canvas);
    expect(replacement.id).toBe('pdf');
    expect(container.childNodes).toHaveLength(1);
    expect(container.firstChild).toBe(replacement);

    await surface.stop();
    expect(container.childNodes).toHaveLength(1);
    expect(container.firstChild).toBe(canvas);
  });

  test('starts Mode B same-layer view with pdf-viewer-view provider', async () => {
    const container = document.createElement('div');
    document.body.appendChild(container);

    const surface = new PdfViewerSurface(container, {
      mode: 'same-layer',
      surfaceId: 'pdf-b',
      source: 'https://example.com/manual.pdf',
      scrollMode: 'single',
      page: 4,
    });

    await surface.start();

    expect(viewMount).toHaveBeenCalledTimes(1);
    expect(surface.resolvedPlacement).toBe('same-layer');
    expect(capturedViewCalls).toHaveLength(1);
    expect(capturedViewCalls[0].element).toBe(container);
    expect(capturedViewCalls[0].options.viewType).toBe('pdf-viewer-view');
    expect(capturedViewCalls[0].options.placement).toBe('same-layer');
    expect(capturedViewCalls[0].options.options).toEqual({
      source: 'https://example.com/manual.pdf',
      page: '4',
      scrollMode: 'single',
    });

    await surface.setVisible(false);
    expect(viewSetVisible).toHaveBeenCalledWith(false);

    await surface.syncGeometry();
    expect(viewSyncGeometry).toHaveBeenCalledTimes(1);

    await surface.stop();
    expect(viewUnmount).toHaveBeenCalledTimes(1);
  });
});
