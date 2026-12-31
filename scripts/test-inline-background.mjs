// Run after bun run build and bunx playwright-core install chromium --only-shell.
import assert from 'node:assert/strict';
import { readFileSync } from 'node:fs';
import { PNG } from 'pngjs';
import { chromium } from 'playwright-core';

const browser = await chromium.launch({ headless: true });
try {
  const page = await browser.newPage();
  await page.addScriptTag({ path: 'node_modules/@capacitor/core/dist/capacitor.js' });
  await page.addScriptTag({ path: 'dist/plugin.js' });
  const source = readFileSync('src/test-fixtures/minimal.pdf').toString('base64');
  for (const css of [
    'background: var(--surface); background-size: cover',
    'background-position-x: 25%',
    'background: var(--surface)',
    'background: var(--surface) !important',
  ]) {
    const states = await page.evaluate(
      async ({ css, source }) => {
        const viewer = window.capacitorPdfViewer.PdfViewer;
        const host = document.createElement('div');
        host.id = 'inline';
        host.style.cssText =
          'position: static; height: 300px; padding: 10px; --surface: linear-gradient(yellow, blue) #102030; ' + css;
        document.body.replaceChildren(host);
        const snapshot = () => {
          const style = getComputedStyle(host);
          const layer = host.querySelector('div');
          const rect = host.getBoundingClientRect();
          return {
            background: [
              style.backgroundImage,
              style.backgroundColor,
              style.backgroundSize,
              style.backgroundPositionX,
              host.style.getPropertyPriority('background'),
            ],
            position: style.position,
            contained:
              !layer ||
              (layer.offsetParent === host &&
                layer.offsetWidth === host.clientWidth &&
                layer.offsetHeight === host.clientHeight),
            color: layer && getComputedStyle(layer).backgroundColor,
            visible: layer && getComputedStyle(layer).visibility,
            top: document.elementFromPoint(rect.x + 30, rect.y + 30)?.tagName,
          };
        };
        const states = [snapshot()];
        await viewer.open({
          source,
          sourceType: 'base64',
          mode: 'inline',
          elementId: host.id,
          backgroundColor: '#223344',
        });
        states.push(snapshot());
        await viewer.setBackgroundColor({ color: '#aabbcc' });
        states.push(snapshot());
        await viewer.hide();
        states.push(snapshot());
        await viewer.show();
        states.push(snapshot());
        await viewer.close();
        states.push(snapshot());
        return states;
      },
      { css, source },
    );
    for (const state of states) assert.deepEqual(state.background, states[0].background, css);
    assert.equal(states.at(-1).position, 'static');
    assert(states.every((state) => state.contained));
    assert.deepEqual(
      states.map((s) => s.top),
      ['DIV', 'IFRAME', 'IFRAME', 'DIV', 'IFRAME', 'DIV'],
    );
    assert.deepEqual(
      states.map((s) => s.visible),
      [null, 'visible', 'visible', 'hidden', 'visible', null],
    );
    assert.equal(states[1].color, 'rgb(34, 51, 68)');
    assert.equal(states[2].color, 'rgb(170, 187, 204)');
    assert.equal(states[4].color, states[2].color);
    console.log('PASS', css);
  }
  // Use a blank frame to isolate the plugin's paint from the browser's PDF renderer.
  await page.setViewportSize({ width: 480, height: 320 });
  await page.evaluate(async (source) => {
    document.body.style.cssText = 'background: white; margin: 20px';
    const host = document.createElement('div');
    host.id = 'inline';
    host.style.cssText = 'width: 360px; height: 200px; padding: 40px';
    document.body.replaceChildren(host);
    await window.capacitorPdfViewer.PdfViewer.open({
      source,
      sourceType: 'base64',
      mode: 'inline',
      elementId: host.id,
      backgroundColor: '#80000000',
    });
    const frame = host.querySelector('iframe');
    frame.srcdoc = '<!doctype html><body id="blank"></body>';
  }, source);
  await page.frameLocator('iframe').locator('#blank').waitFor({ state: 'attached' });
  const { data, width } = PNG.sync.read(await page.screenshot());
  const sample = (x) => {
    const offset = (160 * width + x) * 4;
    return Array.from(data.subarray(offset, offset + 3));
  };
  assert.deepEqual(sample(40), [127, 127, 127]);
  assert.deepEqual(sample(240), [127, 127, 127]);
  console.log('PASS translucent inline background');
} finally {
  await browser.close();
}
