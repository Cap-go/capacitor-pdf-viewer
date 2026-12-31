# @capgo/capacitor-pdf-viewer

<a href="https://capgo.app/?ref=plugin_pdf_viewer"><img src="https://capgo.app/readme-banner.svg?repo=Cap-go/capacitor-pdf-viewer" alt="Capgo - Build Capacitor apps with AI, ship updates instantly" /></a>

<div align="center">
  <p><b>Capgo</b>: push fixes to your Capacitor users in minutes, build signed iOS and Android apps without a Mac, and roll back in one click.</p>
  <h2><a href="https://capgo.app/register/?ref=plugin_pdf_viewer">➡️ Get started for free</a></h2>
  <p>14-day free trial</p>
  <p><a href="https://capgo.app/consulting/?ref=plugin_pdf_viewer">Missing a feature? We'll build the plugin for you 💪</a></p>
</div>

> 🤖 **Building with an AI coding agent?** Install [Capgo skills](https://capgo.app/skills/?ref=plugin_pdf_viewer) so Claude Code, Codex, Cursor, Copilot, or Gemini CLI know how to install and use `@capgo/capacitor-pdf-viewer` in your Capacitor app: `npx skills add Cap-go/capgo-skills`. Then ask your agent: *"Add @capgo/capacitor-pdf-viewer to my Capacitor app and wire it up."* [Agent setup guides](https://capgo.app/agents/?ref=plugin_pdf_viewer) · [Hosted MCP](https://capgo.app/docs/ai/mcp/?ref=plugin_pdf_viewer)

**@capgo/capacitor-pdf-viewer** embeds native PDF viewing in Capacitor apps on iOS, Android, and web. Instead of fighting WebView limitations or shipping a heavy JavaScript PDF renderer, you open files from a path, HTTPS URL (with custom headers), or base64 and get system-grade rendering: page navigation, pinch zoom, continuous or single-page scrolling, password-protected documents, fullscreen or inline layout, and events for load, errors, page changes, link taps, and close. On iOS it uses PDFKit; on Android it uses Pdfium; on web it uses the browser PDF viewer with blob URLs.

**`underWebView` / `toBack` (iOS and Android):** render the native PDF behind a transparent Capacitor WebView and ship fully custom HTML toolbars, page indicators, and chrome without fighting z-order or overlapping iframes. The example app demonstrates this end to end (`Custom UI (toBack)`).

**Custom viewer background:** pass `backgroundColor: '#RRGGBB'` (or `#AARRGGBB`) on `PdfViewer.open()` to tint the area around and between PDF pages on iOS and Android (defaults stay black on Android and system background on iOS). Call `PdfViewer.setBackgroundColor({ color: '#RRGGBB' })` to update the tint while the viewer stays open without reopening the document.

```typescript
await PdfViewer.open({
  source: pdfBase64,
  sourceType: 'base64',
  mode: 'fullscreen',
  backgroundColor: '#1e293b',
});
await PdfViewer.setBackgroundColor({ color: '#0f172a' });
```

Omitting `backgroundColor` keeps each platform's existing default, including in `underWebView` / `toBack` mode (black on Android, clear on iOS).

## Built and maintained with AI

We build, improve and fix our plugins with heavy use of AI, so issues usually get fixed in under a day and pull requests get feedback the same day. A human still reviews, tests and merges 50+ pull requests daily.

- Most plugin issues get a fix pull request the same day, often within a couple of hours, and are usually resolved in one to two days.
- Every pull request goes through our AI review system, usually within minutes.
- Our AI pre-checks tests, code review, conventions and security, then a human reviews, tests and merges.
- A human, Martin, reviews, tests and merges 50+ pull requests every day.
- In the last 90 days, 95% of plugin issues were resolved.

[Learn more about how we build with AI](https://capgo.app/docs/plugins/ai-engineering/)

## Features

- **Foldable ready**: tested on iPhone Duo and Pixel 9 Pro Fold. See [Foldables, tablets and split screen](#foldables-tablets-and-split-screen).
- Open PDFs from a device path, `file://` URL, HTTPS URL, or base64 (including `data:` URIs)
- Optional `headers` when downloading remote URLs (auth tokens, cookies)
- Password support for encrypted PDFs on iOS and Android
- Fullscreen overlay or **inline** mode anchored to a DOM element (`elementId`)
- **underWebView** / **`toBack`**: native PDF behind a transparent WebView with your HTML controls on top
- Continuous vertical scrolling or single-page mode
- Optional **`backgroundColor`** (`#RRGGBB` / `#AARRGGBB`) on open, plus **`setBackgroundColor`** while a viewer is active (iOS, Android, web)
- Programmatic **goToPage**, **nextPage**, **previousPage**, **setZoom**, **hide**, **show**, **updateLayout**, and **close**
- Events: `load`, `pageChange`, `zoomChange`, `error`, `close`, `linkTap`

## Use cases

- Invoices, manuals, and tickets stored on device or returned from your API as base64
- Authenticated document download from a signed URL with custom HTTP headers
- Embedded PDF preview in a form or dashboard region (inline mode)
- Guided reading flows that jump to a page and listen for link taps inside the PDF

## Documentation

- [Plugin docs](https://capgo.app/docs/plugins/pdf-viewer/) on capgo.app
- [Tutorial](https://capgo.app/plugins/capacitor-pdf-viewer/) with install steps and examples
- [Capgo](https://capgo.app/) for live updates, native builds, and plugin support

<p align="center">
  <img src="./docs/screenshots/after-android.png" alt="Android: native PDF behind a custom HTML toolbar (underWebView)" width="280" />
  <img src="./docs/screenshots/after-ios.png" alt="iOS: native PDF behind a custom HTML toolbar (underWebView)" width="280" />
</p>

<p align="center">
  <img src="./docs/screenshots/before-android.png" alt="Android emulator: default fullscreen PDF before custom underWebView UI" width="280" />
  <img src="./docs/screenshots/after-web-desktop.png" alt="Web: custom toolbar markup in the browser (native PDF is mobile only)" width="280" />
</p>

## Compatibility

| Plugin version | Capacitor compatibility | Maintained |
| -------------- | ----------------------- | ---------- |
| v9.\*.\* | v9.\*.\* | ✅ |
| v8.\*.\* | v8.\*.\* | On demand |
| v7.\*.\*       | v7.\*.\*                | On demand   |
| v6.\*.\*       | v6.\*.\*                | On demand   |

Policy:

- New plugins start at version `9.0.0` (Capacitor 9 baseline).
- Backward compatibility for older Capacitor majors is supported on demand.

## Migrating from v8 to v9

v9 of `@capgo/capacitor-pdf-viewer` targets Capacitor 9. Update Capacitor and this plugin together, then sync the native projects:

```bash
npm install @capacitor/core@^9.0.0 @capacitor/cli@^9.0.0 @capacitor/ios@^9.0.0 @capacitor/android@^9.0.0 @capgo/capacitor-pdf-viewer@^9.0.0
npx cap sync
```

Capacitor 9 needs Node.js 24+, iOS 16+ (Xcode 27) and Android minSdk 26 / compileSdk 37. Follow the official [Capacitor 9 update guide](https://capacitorjs.com/docs/updating/9-0) for the app side changes.

No plugin API was removed: the JavaScript API of v9 is the same as v8.

If you use `PdfViewerSurface`, set `plugins.PdfViewer.nativeSurface: true` in your Capacitor config (see [Install](#install)). Nothing else to install.

## Foldables, tablets and split screen

The viewer keeps its layout, current page and zoom when the device folds, unfolds or the window resizes. For an edge-to-edge page, add `viewport-fit=cover` to your viewport meta tag and keep your own controls clear of the screen edges with `env(safe-area-inset-*)` padding.

- **iPhone Duo**: tested on the iPhone Duo simulator (iOS 27.2) on the folded cover screen, the unfolded inner screen, and through a live fold and unfold. Inline viewers re-measure their element 120 ms and 450 ms after a resize; if your page keeps moving that element after that, or reflows it later, close and reopen the inline viewer once the layout settles.
- **Android foldables**: tested on a Pixel 9 Pro Fold emulator (Android 16) folded, unfolded and through a live fold. With `orientation|keyboardHidden|keyboard|screenSize|smallestScreenSize|screenLayout|navigation|density` in `android:configChanges` (the fold-related entries of the current Capacitor app template, which also lists `locale|uiMode`; only add `uiMode` if your app handles theme changes itself, and check projects created from older templates for missing entries) on your activity, the viewer stays open and the current page is kept. If your activity is recreated instead, open the viewer again. Inline viewers re-measure their element after the window settles, polling up to 30 times; this needs the page's layout viewport to match the WebView width (`<meta name="viewport" content="width=device-width, initial-scale=1, viewport-fit=cover">`), so a fixed wide viewport such as 1024 CSS px is not followed. If a transition outlasts that polling, or your page reflows the element later (for example after an async layout change), close and reopen the inline viewer, since `updateLayout` only applies to `underWebView` / `toBack`.

## Install

```bash
bun add @capgo/capacitor-pdf-viewer
bunx cap sync
```

`PdfViewer` works out of the box. For `PdfViewerSurface`, turn on Native Surface in your Capacitor config, then sync. Nothing else to install or edit: the sync hook adds the native code on iOS (Swift Package Manager) and Android. Apps using only `PdfViewer` leave it off and ship no extra code.

```ts
import type { CapacitorConfig } from '@capacitor/cli';
import type { PdfViewerConfig } from '@capgo/capacitor-pdf-viewer';

const config: CapacitorConfig = {
  plugins: {
    PdfViewer: {
      nativeSurface: true,
    } satisfies PdfViewerConfig,
  },
};

export default config;
```

```sh
bunx cap sync
```

With it off, `PdfViewerSurface.start()` rejects.

On iOS the sync hook configures Swift Package Manager, the Capacitor 9 default. CocoaPods apps opt in by hand: add the `NativeSurface` subspec and Native Surface to `ios/App/Podfile`, outside the generated `capacitor_pods` block, then run `bunx cap sync ios`:

```ruby
target 'App' do
  capacitor_pods
  pod 'CapgoCapacitorPdfViewer/NativeSurface', :path => '../../node_modules/@capgo/capacitor-pdf-viewer'
  pod 'CapgoCapacitorNativeSurface', :path => '../../node_modules/@capgo/capacitor-native-surface'
end
```

## iOS setup

No extra Info.plist keys or entitlements are required by this plugin. It uses Apple PDFKit. Remote PDFs use `URLSession` with the headers you pass in `open`. For HTTPS URLs, follow your app's usual App Transport Security rules.

## Android setup

The plugin library targets **minSdk 24** (Android 7.0) and bundles Pdfium (`io.legere:pdfiumandroid`). The plugin `AndroidManifest.xml` is empty: it does not declare `INTERNET`, storage, or FileProvider entries. If you open **https** sources, add `INTERNET` to your **app** manifest:

```xml
<uses-permission android:name="android.permission.INTERNET" />
```

Local files and base64 do not need extra permissions beyond what your app already uses to read those paths.

## Web

No Capacitor sync steps are required for web. URL sources are fetched with your `headers`; `setZoom` is a no-op because zoom is controlled by the browser viewer. Passwords cannot be injected on web; the browser may prompt on its own.

## Usage

```typescript
import { PdfViewer } from '@capgo/capacitor-pdf-viewer';

await PdfViewer.addListener('pageChange', ({ page, pageCount }) => {
  console.log(`Page ${page} of ${pageCount}`);
});

const { pageCount, page } = await PdfViewer.open({
  source: 'https://example.com/manual.pdf',
  headers: { Authorization: 'Bearer YOUR_TOKEN' },
  mode: 'fullscreen',
  scrollMode: 'continuous',
  page: 1,
});

await PdfViewer.goToPage({ page: 2 });
await PdfViewer.setZoom({ scale: 1.25 });
await PdfViewer.close();
```

**Inline preview** in a div:

```typescript
await PdfViewer.open({
  source: base64FromYourApi,
  sourceType: 'base64',
  mode: 'inline',
  elementId: 'pdf-host',
});
```

**Password-protected file** (iOS and Android):

```typescript
await PdfViewer.open({
  source: '/path/on/device/encrypted.pdf',
  sourceType: 'path',
  password: 'secret',
});
```

On native shells, loading a PDF from the WebView origin URL often fails because that origin is not a real file server. Fetch the bytes in JavaScript and pass `sourceType: 'base64'` instead (see `example-app/`).

## Build your own PDF viewer UI

Use **`mode: 'underWebView'`** (or **`toBack: true`**) when you want PDFKit / Pdfium rendering with **zero native chrome**. The PDF sits **behind** your Capacitor WebView. You draw buttons, page indicators, and toolbars in HTML while the native layer handles scroll, pinch zoom, and link hit testing through transparent areas.

**Why:** Full control over branding and UX (Ionic, Tailwind, or plain HTML) without reimplementing PDF rendering in JavaScript.

**Setup:** Make the WebView stack transparent so the PDF shows through (same idea as [`@capgo/camera-preview`](https://github.com/Cap-go/capacitor-camera-preview)):

```css
html,
body {
  background: transparent !important;
}

/* Let touches reach the PDF except on your controls */
body.pdf-reading {
  pointer-events: none;
}

.custom-toolbar,
.custom-toolbar button,
.custom-pdf-ui button,
[data-capgo-pdf-interactive],
[data-capgo-pdf-interactive] button {
  pointer-events: auto;
}
```

On Android and iOS the plugin places the PDF below the WebView, makes the WebView stack transparent, and routes touches outside interactive HTML controls to the native PDF view. The native touch router treats only nodes matching the selectors below as interactive (their `getBoundingClientRect()` regions receive WebView touches). Touches outside those regions go to the PDF. `pointer-events` is checked only on matched nodes, not on arbitrary DOM elements:

- `button`, `a`, `input`, `textarea`, `select`, `label`
- any element with **`data-capgo-pdf-interactive`** (use this on a toolbar container so the whole bar stays tappable)
- elements matching **`.custom-toolbar`** or **`.custom-pdf-ui button`**

Elements with `pointer-events: none`, `visibility: hidden`, or `display: none`, or inside a `[hidden]` ancestor, are ignored. Use `pointer-events: none` on non-interactive page regions and `pointer-events: auto` on controls (see CSS above). On Android the plugin also calls `requestTransparentRegion` for correct compositing. On iOS a native hit-test wrapper applies the same rules while the WebView keeps HTML controls.

**Example (custom toolbar):**

```html
<div class="custom-toolbar pdf-toolbar" data-capgo-pdf-interactive>
  <button type="button" id="prev">Prev</button>
  <span id="pageLabel">1 / 1</span>
  <button type="button" id="next">Next</button>
  <button type="button" id="zoomOut">-</button>
  <button type="button" id="zoomIn">+</button>
  <button type="button" id="closePdf">Close</button>
</div>
```

```typescript
import { PdfViewer } from '@capgo/capacitor-pdf-viewer';

document.body.classList.add('pdf-reading');

await PdfViewer.addListener('pageChange', ({ page, pageCount }) => {
  document.getElementById('pageLabel').textContent = `${page} / ${pageCount}`;
});

await PdfViewer.addListener('close', () => {
  document.body.classList.remove('pdf-reading');
});

await PdfViewer.addListener('zoomChange', ({ scale }) => {
  console.log('zoom', scale);
});

await PdfViewer.open({
  source: pdfBase64,
  sourceType: 'base64',
  mode: 'underWebView',
  toBack: true,
  nativeUi: false,
  scrollMode: 'continuous',
});

document.getElementById('prev').onclick = () => PdfViewer.previousPage();
document.getElementById('next').onclick = () => PdfViewer.nextPage();
document.getElementById('zoomOut').onclick = () => PdfViewer.setZoom({ scale: 0.75 });
document.getElementById('zoomIn').onclick = async () => {
  await PdfViewer.setZoom({ scale: 1.25 });
};
document.getElementById('closePdf').onclick = () => PdfViewer.close();
```

Optional **`layout`** (CSS pixels relative to the WebView viewport) or call **`updateLayout()`** after rotation:

```typescript
await PdfViewer.updateLayout({ x: 0, y: 0, width: 360, height: 640 });
```

**Web:** `underWebView` / `toBack` is not available in the browser implementation. Use fullscreen or inline on web, or test custom UI on iOS/Android.

See **`example-app/`** (button **Custom UI (toBack)**) for a working demo.

## Native Surface

Use `PdfViewerSurface` to embed the native PDF viewer inside your page through Native Surface, turned on with `plugins.PdfViewer.nativeSurface: true` (see [Install](#install)). Mode A gives full CSS compositing (z-index, transforms, scrolling); Mode B places a real native view, which is same-layer on iOS and a clipped overlay above the WebView on Android, so CSS z-index and transforms do not apply to it there:

- **Mode A (`mode: 'canvas'`, `producer: 'pdf-viewer'`)**: streams hardware-encoded native PDF frames (PDFKit on iOS, Pdfium on Android) directly into a `<canvas>` with pan drag, pinch-to-zoom, `setPage`, `nextPage`, `prevPage`, `setZoom`, and `load`.
- **Mode B (`mode: 'same-layer'`, `viewType: 'pdf-viewer-view'`)**: mounts a genuine native `PDFView` (iOS) / `PdfViewerView` (Android) synchronized to a DOM element. With `scrollMode: 'single'`, users swipe between pages; `setPage`, `setZoom`, `load` and the other commands only apply to Mode A.

```typescript
import { PdfViewerSurface } from '@capgo/capacitor-pdf-viewer';

// Mode A: interactive GPU-to-Canvas PDF renderer
const surface = new PdfViewerSurface(document.querySelector('canvas')!, {
  mode: 'canvas',
  source: 'https://example.com/manual.pdf',
  page: 1,
  zoom: 1,
});
await surface.start();

// start() and load() return before the document is ready. Until then, page commands do nothing, or still
// apply to the previous document when load() is replacing one.
async function waitForDocument() {
  for (;;) {
    const { result } = await surface.sendCommand('getState');
    if (result?.ready) return;
    if (!result?.loading) throw new Error(String(result?.status ?? 'PDF surface is not running'));
    await new Promise((resolve) => setTimeout(resolve, 100));
  }
}

await waitForDocument();
await surface.nextPage();
await surface.setZoom(1.5);

// Call this when the view goes away. It cancels a download that is still in flight, and discards the result of
// any other load that finishes later. Replacing a document with load() does the same for the previous load.
async function onDestroy() {
  await surface.stop();
}

// Mode B: genuine native PDFView / PdfViewerView same-layer host
const nativeView = new PdfViewerSurface(document.getElementById('pdf-slot')!, {
  mode: 'same-layer',
  source: 'https://example.com/manual.pdf',
  scrollMode: 'continuous',
});
await nativeView.start();
```

### Resizing and rotation

- **Mode A on iOS**: the stream follows the canvas size (`autoResize`, on by default).
- **Mode A on Android**: the stream keeps the size it was started with, even with `autoResize`, because `@capgo/capacitor-native-surface` does not resize the Android video encoder. After a rotation or another aspect ratio change:
  - Set `object-fit: contain` on your `<canvas>` so the page is letterboxed instead of stretched. If you pass a container element, the canvas created inside it already has this style. While letterboxed, drags and pinches are still measured against the whole canvas element, so panning may not track the finger exactly.
  - To fill the new size, call `await surface.stop()` then `await surface.start()`. This reopens the document, page and zoom passed to the constructor. To keep the user's position, read `page` and `zoom` with `sendCommand('getState')` before stopping, then call `setPage` and `setZoom` once the document is ready again. If you set a fixed `width` and `height`, create a new `PdfViewerSurface` with the new values instead.
- **Mode B (`same-layer`)**: the native view resizes with its DOM element on both platforms. Prefer it when the layout changes size often.

<!-- capgo-related-plugins:start -->
## Related Capgo Plugins

### Need more features? Full-suite Capgo plugins

This plugin is a focused, lightweight package. If you need a broader native feature set in one plugin:

- [`@capgo/capacitor-file-opener`](https://github.com/Cap-go/capacitor-file-opener) ([docs](https://capgo.app/docs/plugins/file-opener/)) — Need more than Opening and viewing PDF documents on iOS and Android? `@capgo/capacitor-file-opener` includes this plus Opening any non-PDF local file type (DOCX, spreadsheets, images, videos, APKs, archives) via the OS viewer or app chooser.

### Complementary Capgo plugins

- [`@capgo/capacitor-pdf-generator`](https://github.com/Cap-go/capacitor-pdf-generator) ([docs](https://capgo.app/docs/plugins/pdf-generator/)) — Generate PDFs from HTML/URLs with `capacitor-pdf-generator` and display them in-app with `capacitor-pdf-viewer`.

<!-- capgo-related-plugins:end -->

## API

<docgen-index>

* [`open(...)`](#open)
* [`close()`](#close)
* [`goToPage(...)`](#gotopage)
* [`nextPage()`](#nextpage)
* [`previousPage()`](#previouspage)
* [`setZoom(...)`](#setzoom)
* [`setBackgroundColor(...)`](#setbackgroundcolor)
* [`getViewerBackgroundColor()`](#getviewerbackgroundcolor)
* [`getPageCount()`](#getpagecount)
* [`getCurrentPage()`](#getcurrentpage)
* [`hide()`](#hide)
* [`show()`](#show)
* [`updateLayout(...)`](#updatelayout)
* [`getPluginVersion()`](#getpluginversion)
* [`addListener('load', ...)`](#addlistenerload-)
* [`addListener('pageChange', ...)`](#addlistenerpagechange-)
* [`addListener('zoomChange', ...)`](#addlistenerzoomchange-)
* [`addListener('error', ...)`](#addlistenererror-)
* [`addListener('close', ...)`](#addlistenerclose-)
* [`addListener('linkTap', ...)`](#addlistenerlinktap-)
* [Interfaces](#interfaces)
* [Type Aliases](#type-aliases)

</docgen-index>

<docgen-api>
<!--Update the source file JSDoc comments and rerun docgen to update the docs below-->

Native PDF viewer for Capacitor (PDFKit on iOS, Pdfium on Android, browser viewer on web).

### open(...)

```typescript
open(options: OpenPdfOptions) => Promise<OpenPdfResult>
```

Open a PDF from a file, path, URL, or base64 source.

| Param         | Type                                                      |
| ------------- | --------------------------------------------------------- |
| **`options`** | <code><a href="#openpdfoptions">OpenPdfOptions</a></code> |

**Returns:** <code>Promise&lt;<a href="#openpdfresult">OpenPdfResult</a>&gt;</code>

**Since:** 8.0.0

--------------------


### close()

```typescript
close() => Promise<void>
```

Close the active viewer and remove any overlay.

**Since:** 8.0.0

--------------------


### goToPage(...)

```typescript
goToPage(options: GoToPageOptions) => Promise<void>
```

Jump to a 1-based page number in the open document.

| Param         | Type                                                        |
| ------------- | ----------------------------------------------------------- |
| **`options`** | <code><a href="#gotopageoptions">GoToPageOptions</a></code> |

**Since:** 8.0.0

--------------------


### nextPage()

```typescript
nextPage() => Promise<void>
```

Move to the next page when one exists.

On web the browser PDF viewer does not report total pages, so {@link PdfViewerPlugin.getPageCount}
stays at `1` and this method cannot advance past page `1` unless you call {@link PdfViewerPlugin.goToPage}
with a higher page number yourself.

**Since:** 8.0.0

--------------------


### previousPage()

```typescript
previousPage() => Promise<void>
```

Move to the previous page when one exists.

On web, page navigation follows the same limitations as {@link PdfViewerPlugin.nextPage}.

**Since:** 8.0.0

--------------------


### setZoom(...)

```typescript
setZoom(options: SetZoomOptions) => Promise<void>
```

Set the zoom scale multiplier (`1` is the default fit scale on native).
On web this resolves without changing the browser viewer zoom.

| Param         | Type                                                      |
| ------------- | --------------------------------------------------------- |
| **`options`** | <code><a href="#setzoomoptions">SetZoomOptions</a></code> |

**Since:** 8.0.0

--------------------


### setBackgroundColor(...)

```typescript
setBackgroundColor(options: SetBackgroundColorOptions) => Promise<void>
```

Set the viewer background color while a PDF is open.

| Param         | Type                                                                            |
| ------------- | ------------------------------------------------------------------------------- |
| **`options`** | <code><a href="#setbackgroundcoloroptions">SetBackgroundColorOptions</a></code> |

**Since:** 9.1.0

--------------------


### getViewerBackgroundColor()

```typescript
getViewerBackgroundColor() => Promise<ViewerBackgroundColorResult>
```

Read the viewer background color while a PDF is open.

Native platforms report the color of the PDF canvas. Web reports the color configured through this plugin, or
the viewer default when none was set; it does not inspect styles your app applies to the inline host.

**Returns:** <code>Promise&lt;<a href="#viewerbackgroundcolorresult">ViewerBackgroundColorResult</a>&gt;</code>

**Since:** 9.1.0

--------------------


### getPageCount()

```typescript
getPageCount() => Promise<PdfPageCountResult>
```

Read the total page count of the open document.

On web this always returns `1` because the embedded browser PDF viewer does not expose
a reliable page count to JavaScript.

**Returns:** <code>Promise&lt;<a href="#pdfpagecountresult">PdfPageCountResult</a>&gt;</code>

**Since:** 8.0.0

--------------------


### getCurrentPage()

```typescript
getCurrentPage() => Promise<PdfCurrentPageResult>
```

Read the current 1-based page index.

On web this reflects the last page set by {@link PdfViewerPlugin.open} or
{@link PdfViewerPlugin.goToPage} only; scrolling inside the browser viewer does not update it.

**Returns:** <code>Promise&lt;<a href="#pdfcurrentpageresult">PdfCurrentPageResult</a>&gt;</code>

**Since:** 8.0.0

--------------------


### hide()

```typescript
hide() => Promise<void>
```

Hide the PDF viewer layer without unloading the document.

Android and web accept this in any open mode (fullscreen, inline, or underWebView).
iOS accepts it only in `underWebView` or `inline` mode and rejects other modes.

**Since:** 8.0.0

--------------------


### show()

```typescript
show() => Promise<void>
```

Show the PDF viewer layer after {@link PdfViewerPlugin.hide}.

Android and web accept this in any open mode. iOS accepts it only in `underWebView` or `inline` mode.

**Since:** 8.0.0

--------------------


### updateLayout(...)

```typescript
updateLayout(options: PdfLayoutOptions) => Promise<void>
```

Reposition or resize the native PDF when using `underWebView` / `toBack`.

On web this call is rejected because under-WebView presentation is not available.

| Param         | Type                                                          |
| ------------- | ------------------------------------------------------------- |
| **`options`** | <code><a href="#pdflayoutoptions">PdfLayoutOptions</a></code> |

**Since:** 8.0.0

--------------------


### getPluginVersion()

```typescript
getPluginVersion() => Promise<PluginVersionResult>
```

Get the native or web implementation version marker.

**Returns:** <code>Promise&lt;<a href="#pluginversionresult">PluginVersionResult</a>&gt;</code>

**Since:** 8.0.0

--------------------


### addListener('load', ...)

```typescript
addListener(eventName: 'load', listenerFunc: (event: PdfLoadEvent) => void) => Promise<PluginListenerHandle>
```

Listen for successful PDF load.

| Param              | Type                                                                      |
| ------------------ | ------------------------------------------------------------------------- |
| **`eventName`**    | <code>'load'</code>                                                       |
| **`listenerFunc`** | <code>(event: <a href="#pdfloadevent">PdfLoadEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

**Since:** 8.0.0

--------------------


### addListener('pageChange', ...)

```typescript
addListener(eventName: 'pageChange', listenerFunc: (event: PdfPageChangeEvent) => void) => Promise<PluginListenerHandle>
```

Listen for page changes while the user scrolls or when {@link PdfViewerPlugin.goToPage} runs.

| Param              | Type                                                                                  |
| ------------------ | ------------------------------------------------------------------------------------- |
| **`eventName`**    | <code>'pageChange'</code>                                                             |
| **`listenerFunc`** | <code>(event: <a href="#pdfpagechangeevent">PdfPageChangeEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

**Since:** 8.0.0

--------------------


### addListener('zoomChange', ...)

```typescript
addListener(eventName: 'zoomChange', listenerFunc: (event: PdfZoomChangeEvent) => void) => Promise<PluginListenerHandle>
```

Listen for zoom changes from pinch gestures or {@link PdfViewerPlugin.setZoom}.

| Param              | Type                                                                                  |
| ------------------ | ------------------------------------------------------------------------------------- |
| **`eventName`**    | <code>'zoomChange'</code>                                                             |
| **`listenerFunc`** | <code>(event: <a href="#pdfzoomchangeevent">PdfZoomChangeEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

**Since:** 8.0.0

--------------------


### addListener('error', ...)

```typescript
addListener(eventName: 'error', listenerFunc: (event: PdfErrorEvent) => void) => Promise<PluginListenerHandle>
```

Listen for errors while opening or displaying a PDF.

| Param              | Type                                                                        |
| ------------------ | --------------------------------------------------------------------------- |
| **`eventName`**    | <code>'error'</code>                                                        |
| **`listenerFunc`** | <code>(event: <a href="#pdferrorevent">PdfErrorEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

**Since:** 8.0.0

--------------------


### addListener('close', ...)

```typescript
addListener(eventName: 'close', listenerFunc: (event: PdfCloseEvent) => void) => Promise<PluginListenerHandle>
```

Listen for viewer close (user gesture or {@link PdfViewerPlugin.close}).

| Param              | Type                                                                        |
| ------------------ | --------------------------------------------------------------------------- |
| **`eventName`**    | <code>'close'</code>                                                        |
| **`listenerFunc`** | <code>(event: <a href="#pdfcloseevent">PdfCloseEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

**Since:** 8.0.0

--------------------


### addListener('linkTap', ...)

```typescript
addListener(eventName: 'linkTap', listenerFunc: (event: PdfLinkTapEvent) => void) => Promise<PluginListenerHandle>
```

Listen for taps on links inside the PDF.

| Param              | Type                                                                            |
| ------------------ | ------------------------------------------------------------------------------- |
| **`eventName`**    | <code>'linkTap'</code>                                                          |
| **`listenerFunc`** | <code>(event: <a href="#pdflinktapevent">PdfLinkTapEvent</a>) =&gt; void</code> |

**Returns:** <code>Promise&lt;<a href="#pluginlistenerhandle">PluginListenerHandle</a>&gt;</code>

**Since:** 8.0.0

--------------------


### Interfaces


#### OpenPdfResult

Result returned after a PDF successfully opens.

| Prop            | Type                | Description                            |
| --------------- | ------------------- | -------------------------------------- |
| **`pageCount`** | <code>number</code> | Total number of pages in the document. |
| **`page`**      | <code>number</code> | Current page, 1-based.                 |


#### OpenPdfOptions

Options for {@link PdfViewerPlugin.open}.

| Prop                  | Type                                                            | Description                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                 | Default                   | Since |
| --------------------- | --------------------------------------------------------------- | ------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------------- | ------------------------- | ----- |
| **`source`**          | <code>string</code>                                             | PDF location: file URL, device path, https URL, or base64 (raw or `data:` URI).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                             |                           |       |
| **`sourceType`**      | <code><a href="#pdfsourcetype">PdfSourceType</a></code>         | Explicit source kind. When omitted: - `data:` or raw base64 without a scheme =&gt; `base64` - `http`/`https` =&gt; `url` - otherwise =&gt; `file` (treated like a path or file URL; `path` is an alias on native)                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                           |                           | 8.0.0 |
| **`headers`**         | <code><a href="#record">Record</a>&lt;string, string&gt;</code> | HTTP headers used when downloading an https `url` source (for example auth tokens).                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         |                           | 8.0.0 |
| **`password`**        | <code>string</code>                                             | Password for encrypted PDFs on iOS and Android. On web the password cannot be injected into the browser viewer; the browser may still prompt.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                               |                           | 8.0.0 |
| **`mode`**            | <code><a href="#pdfdisplaymode">PdfDisplayMode</a></code>       | How to present the viewer.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                  | <code>'fullscreen'</code> | 8.0.0 |
| **`toBack`**          | <code>boolean</code>                                            | Shorthand for `mode: 'underWebView'`. When true, the native PDF is placed behind a transparent WebView so your HTML controls sit on top. Implies `nativeUi: false`. On web, `toBack: true` and `mode: 'underWebView'` are rejected.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                         | <code>false</code>        | 8.0.0 |
| **`nativeUi`**        | <code>boolean</code>                                            | When false, hides all native chrome (close button, toolbars). Defaults to false when `toBack` or `mode` is `underWebView`, otherwise true for fullscreen. On web, `nativeUi: false` with `mode: 'fullscreen'` is rejected. Use `inline` mode with `elementId`, or keep `nativeUi` enabled. With native UI in fullscreen mode, the viewer can also be dismissed (emitting `close`) by the Android system back gesture, the iOS VoiceOver escape gesture or hardware Esc key, and Escape on web. On web, Escape is handled while focus is on the overlay's own controls; once focus is inside the browser's built-in PDF viewer, that viewer consumes key events (they never reach the page), so use the Close button or Shift+Tab out first. |                           | 8.0.0 |
| **`layout`**          | <code><a href="#pdflayoutoptions">PdfLayoutOptions</a></code>   | Layout for `underWebView` / `toBack`. Ignored for inline and classic fullscreen overlay.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                    |                           | 8.0.0 |
| **`elementId`**       | <code>string</code>                                             | DOM element id used when `mode` is `inline`. Native code measures this element and places the viewer over it. On iOS and Android the viewer measures the element again and follows it when the WebView is resized (rotation, folding or unfolding a foldable, multi-window resize). It does not follow page scrolling.                                                                                                                                                                                                                                                                                                                                                                                                                      |                           | 8.0.0 |
| **`page`**            | <code>number</code>                                             | Initial page, 1-based.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                      |                           | 8.0.0 |
| **`scrollMode`**      | <code><a href="#pdfscrollmode">PdfScrollMode</a></code>         | Scroll behavior inside the viewer.                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                                          | <code>'continuous'</code> | 8.0.0 |
| **`backgroundColor`** | <code>string</code>                                             | Background color for the area around and between PDF pages (`#RRGGBB` or `#AARRGGBB`). When omitted or invalid, Android uses black and iOS uses `systemBackground` (clear in `underWebView`). On web this colors the backdrop behind the transparent PDF frame without changing the inline host background.                                                                                                                                                                                                                                                                                                                                                                                                                                 |                           | 9.1.0 |


#### PdfLayoutOptions

Layout rectangle for `underWebView` / `toBack` presentation, in CSS pixels relative to the WebView viewport.
Omit width and height to fill the WebView bounds.

| Prop         | Type                | Description                                                                                         |
| ------------ | ------------------- | --------------------------------------------------------------------------------------------------- |
| **`x`**      | <code>number</code> | Horizontal origin in CSS pixels from the WebView viewport left edge.                                |
| **`y`**      | <code>number</code> | Vertical origin in CSS pixels from the WebView viewport top edge.                                   |
| **`width`**  | <code>number</code> | Width in CSS pixels. When omitted, or when the value is `0` or negative, fills the WebView width.   |
| **`height`** | <code>number</code> | Height in CSS pixels. When omitted, or when the value is `0` or negative, fills the WebView height. |


#### GoToPageOptions

Options for {@link PdfViewerPlugin.goToPage}.

| Prop       | Type                | Description           |
| ---------- | ------------------- | --------------------- |
| **`page`** | <code>number</code> | Target page, 1-based. |


#### SetZoomOptions

Options for {@link PdfViewerPlugin.setZoom}.

| Prop        | Type                | Description                                              |
| ----------- | ------------------- | -------------------------------------------------------- |
| **`scale`** | <code>number</code> | Zoom multiplier. `1` is the default fit scale on native. |


#### SetBackgroundColorOptions

Options for {@link PdfViewerPlugin.setBackgroundColor}.

| Prop        | Type                | Description                                                                |
| ----------- | ------------------- | -------------------------------------------------------------------------- |
| **`color`** | <code>string</code> | Hex color (`#RRGGBB` or `#AARRGGBB`) applied around and between PDF pages. |


#### ViewerBackgroundColorResult

Result from {@link PdfViewerPlugin.getViewerBackgroundColor}.

| Prop        | Type                | Description                              |
| ----------- | ------------------- | ---------------------------------------- |
| **`color`** | <code>string</code> | Active viewer background as `#AARRGGBB`. |


#### PdfPageCountResult

Page count payload.

| Prop            | Type                | Description            |
| --------------- | ------------------- | ---------------------- |
| **`pageCount`** | <code>number</code> | Total number of pages. |


#### PdfCurrentPageResult

Current page payload.

| Prop       | Type                | Description            |
| ---------- | ------------------- | ---------------------- |
| **`page`** | <code>number</code> | Current page, 1-based. |


#### PluginVersionResult

Plugin version payload from {@link PdfViewerPlugin.getPluginVersion}.

| Prop          | Type                | Description                                                                                         |
| ------------- | ------------------- | --------------------------------------------------------------------------------------------------- |
| **`version`** | <code>string</code> | Version identifier returned by the platform implementation (`native` on iOS/Android, `web` on web). |


#### PluginListenerHandle

| Prop         | Type                                      |
| ------------ | ----------------------------------------- |
| **`remove`** | <code>() =&gt; Promise&lt;void&gt;</code> |


#### PdfLoadEvent

Payload for the `load` event.

| Prop            | Type                | Description            |
| --------------- | ------------------- | ---------------------- |
| **`pageCount`** | <code>number</code> | Total number of pages. |
| **`page`**      | <code>number</code> | Current page, 1-based. |


#### PdfPageChangeEvent

Payload for the `pageChange` event.

| Prop            | Type                | Description            |
| --------------- | ------------------- | ---------------------- |
| **`page`**      | <code>number</code> | Current page, 1-based. |
| **`pageCount`** | <code>number</code> | Total number of pages. |


#### PdfZoomChangeEvent

Payload for the `zoomChange` event.

| Prop        | Type                | Description                                                               |
| ----------- | ------------------- | ------------------------------------------------------------------------- |
| **`scale`** | <code>number</code> | Zoom multiplier relative to the fit default (`1` is width fit on native). |


#### PdfErrorEvent

Payload for the `error` event.

| Prop          | Type                | Description                   |
| ------------- | ------------------- | ----------------------------- |
| **`message`** | <code>string</code> | Human-readable error message. |


#### PdfLinkTapEvent

Payload for the `linkTap` event.

| Prop      | Type                | Description                         |
| --------- | ------------------- | ----------------------------------- |
| **`url`** | <code>string</code> | Destination URL of the tapped link. |


### Type Aliases


#### PdfSourceType

How the `source` string should be interpreted.
When omitted, the plugin infers the type from the string shape.

<code>'file' | 'path' | 'url' | 'base64'</code>


#### Record

Construct a type with a set of properties K of type T

<code>{
 [P in K]: T;
 }</code>


#### PdfDisplayMode

Presentation mode for the viewer.

- `fullscreen`: covers the app with a native or browser overlay.
- `inline`: places the viewer over a DOM element identified by `elementId`.
- `underWebView`: native PDF behind a transparent WebView (see `toBack`); use HTML for chrome. iOS and Android only.

<code>'fullscreen' | 'inline' | 'underWebView'</code>


#### PdfScrollMode

Page scrolling behavior.

- `continuous`: pages flow vertically as one scrollable document.
- `single`: one page at a time.

<code>'continuous' | 'single'</code>


#### PdfCloseEvent

Payload for the `close` event (empty object).

<code><a href="#record">Record</a>&lt;string, never&gt;</code>

</docgen-api>
