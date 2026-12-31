import { afterEach, beforeEach, describe, expect, it } from 'bun:test';
import { spawnSync } from 'node:child_process';
import { chmodSync, existsSync, mkdirSync, mkdtempSync, readFileSync, rmSync, writeFileSync } from 'node:fs';
import { tmpdir } from 'node:os';
import { dirname, join } from 'node:path';
import process from 'node:process';
import { fileURLToPath, URL } from 'node:url';

import * as Bun from 'bun';
import { PNG } from 'pngjs';

import { E2E_MARGIN_ZOOM, createCloseGate, waitForColor } from '../../example-app/src/e2e-sync.js';

const root = fileURLToPath(new URL('../..', import.meta.url));
const flowsDir = join(root, 'example-app/.maestro/background-color');
const read = (path) => readFileSync(join(root, path), 'utf8');

let dir;
beforeEach(() => {
  dir = mkdtempSync(join(tmpdir(), 'maestro-scripts-'));
});
afterEach(() => {
  rmSync(dir, { recursive: true, force: true });
});

const write = (path, content) => {
  mkdirSync(dirname(path), { recursive: true });
  writeFileSync(path, content);
  return path;
};

const run = (command, args, env = {}) => {
  const result = spawnSync(command, args, {
    encoding: 'utf8',
    env: { PATH: process.env.PATH, HOME: dir, TMPDIR: dir, ...env },
  });
  return { status: result.status, output: `${result.stdout}${result.stderr}` };
};

/** Lay out the two sample pages (612x792 pt) the way PdfViewerView does on a 1080x2400 screen. */
const androidScreenshot = (path, { zoom, color, inline }) => {
  const [width, height] = [1080, 2400];
  const png = new PNG({ width, height });
  const top = inline ? height * 0.5 : 0;
  const bottom = inline ? height * 0.95 : height;
  const pageWidth = width * zoom;
  const pageHeight = (pageWidth * 792) / 612;
  const gap = 8 * 2.625;
  const left = Math.max(0, (width - pageWidth) / 2);
  for (let y = 0; y < height; y += 1) {
    for (let x = 0; x < width; x += 1) {
      const pageY = y - top;
      const inViewer = pageY >= 0 && y < bottom;
      const onPage =
        x >= left &&
        x < left + pageWidth &&
        (pageY < pageHeight || (pageY >= pageHeight + gap && pageY < pageHeight * 2 + gap));
      const rgb = !inViewer ? [0, 36, 68] : onPage ? [255, 255, 255] : color;
      png.data.set([...rgb, 255], (y * width + x) * 4);
    }
  }
  return write(path, PNG.sync.write(png));
};

const inlineEnv = { CAPGO_MAESTRO_VIEW_MODE: 'inline', CAPGO_MAESTRO_VIEWER_RECT: '0,0.5,1,0.45' };
const checkPixels = (png, env) =>
  run('bun', [join(root, 'scripts/maestro/check-margin-pixel.mjs'), png, '51', '85', '119'], env);

describe('check-margin-pixel on the Android page layout', () => {
  for (const inline of [false, true]) {
    const mode = inline ? 'inline' : 'fullscreen';
    const env = inline ? inlineEnv : { CAPGO_MAESTRO_VIEW_MODE: 'fullscreen' };

    it(`${mode}: passes on a correctly colored viewer at the E2E zoom`, () => {
      const png = androidScreenshot(join(dir, 'ok.png'), { zoom: E2E_MARGIN_ZOOM, color: [51, 85, 119], inline });
      expect(checkPixels(png, env)).toMatchObject({ status: 0 });
    });

    it(`${mode}: fails on the initial color, and at fit zoom where the page hides the margins`, () => {
      const stale = androidScreenshot(join(dir, 'stale.png'), {
        zoom: E2E_MARGIN_ZOOM,
        color: [170, 34, 17],
        inline,
      });
      expect(checkPixels(stale, env).status).toBe(1);
      const fit = androidScreenshot(join(dir, 'fit.png'), { zoom: 1, color: [51, 85, 119], inline });
      expect(checkPixels(fit, env).status).toBe(1);
    });
  }
});

describe('post-maestro-checks', () => {
  // Run a copy, so the docs screenshots it writes land in the temporary directory.
  const postCheck = (flowEntry, flows) => {
    write(
      join(dir, 'scripts/maestro/post-maestro-checks.sh'),
      readFileSync(join(root, 'scripts/maestro/post-maestro-checks.sh')),
    );
    write(join(dir, 'scripts/maestro/check-margin-pixel.mjs'), 'process.exit(0);\n');
    const results = join(dir, 'results');
    for (const [name, content] of Object.entries(flows)) {
      write(join(results, 'maestro-workspace', name), content);
    }
    if (flowEntry) {
      write(join(results, 'maestro-workspace/config.yaml'), `testOutputDir: x\nflows:\n  - ${flowEntry}\n`);
    }
    return run('bash', [join(dir, 'scripts/maestro/post-maestro-checks.sh'), results]);
  };
  const flows = Object.fromEntries(
    ['auto', 'fullscreen', 'relaunch'].map((name) => {
      const file = `background-color-${name}.yaml`;
      return [file, readFileSync(join(flowsDir, file), 'utf8')];
    }),
  );

  it('skips the pixel checks for the standalone relaunch flow', () => {
    const result = postCheck('background-color-relaunch.yaml', flows);
    expect(result.output).toContain('skipping the pixel checks');
    expect(result.status).toBe(0);
  });

  it.each(['background-color-auto.yaml', 'background-color-fullscreen.yaml', '"*.yaml"'])(
    'fails when %s produced no screenshots',
    (entry) => {
      const result = postCheck(entry, flows);
      expect(result.output).toContain('Maestro screenshots missing');
      expect(result.status).toBe(1);
    },
  );

  it.each(['background-color-auto.yaml # color checks', 'missing.yaml'])(
    'requires screenshots when relaunch is paired with %s',
    (entry) => {
      const result = postCheck(`background-color-relaunch.yaml\n  - ${entry}`, flows);
      expect(result.output).toContain('Maestro screenshots missing');
      expect(result.status).toBe(1);
    },
  );

  it('still requires screenshots when the flows are unknown or use subflows', () => {
    expect(postCheck(null, flows).status).toBe(1);
    expect(postCheck('sub.yaml', { 'sub.yaml': '---\n- runFlow: other.yaml\n' }).status).toBe(1);
  });

  it.each([
    '- takeScreenshot:\n    path: e2e-custom-bg-open',
    '- takeScreenshot:\n    path: e2e-default-bg-open',
    '- "takeScreenshot": e2e-custom-bg-open',
    "- 'takeScreenshot': e2e-default-bg-open",
    '- "takeScreenshot": { path: e2e-default-bg-open }',
    "- 'takeScreenshot': { path: e2e-custom-bg-open }",
    '- "runFlow": other.yaml',
    "- 'runFlow': other.yaml",
    '- "runFlow": { file: other.yaml }',
    "- 'runFlow': { file: other.yaml }",
    'appId: x\n---\n- repeat:\n    commands:\n      - takeScreenshot: e2e-custom-bg-open',
    '- takeScreenshot: { path: other, options: [e2e-default-bg-open] }',
    '- retry: { file: other.yaml }',
    '- takeScreenshot: ${S}',
    '- takeScreenshot: { path: "${S}" }',
    '- takeScreenshot: shots/${S}-open',
    '- takeScreenshot: { unknown: other }',
    '- takeScreenshot: { path: 42 }',
    '- tapOn: [invalid',
    '',
    'appId: x\n---\n',
    '[]',
  ])('requires screenshots for relevant or uncertain YAML %j', (yaml) => {
    const result = postCheck('flow.yaml', { 'flow.yaml': yaml });
    expect(result.output).toContain('Maestro screenshots missing');
    expect(result.status).toBe(1);
  });

  it('skips unrelated screenshots in shorthand and map form', () => {
    const yaml = '- takeScreenshot: login\n- back\n- "takeScreenshot": { path: home }';
    expect(postCheck('flow.yaml', { 'flow.yaml': yaml }).status).toBe(0);
  });

  it('passes when the promised screenshots exist', () => {
    write(join(dir, 'results/e2e-custom-bg-open.png'), 'custom');
    write(join(dir, 'results/e2e-default-bg-open.png'), 'default');
    expect(postCheck('background-color-auto.yaml', flows).status).toBe(0);
  });
});

describe('fullscreen flow', () => {
  it('matches the native accessibility label and closes only after each screenshot', () => {
    const flow = read('example-app/.maestro/background-color/background-color-fullscreen.yaml');
    const label = 'Close PDF viewer';
    expect(read('android/src/main/res/values/strings.xml')).toContain(`>${label}</string>`);
    expect(read('ios/Sources/PdfViewerPlugin/PdfViewerSession.swift')).toContain(`accessibilityLabel = "${label}"`);
    expect(flow).not.toMatch(/'Close'/);
    for (const shot of ['e2e-custom-bg-open', 'e2e-default-bg-open']) {
      expect(flow).toContain(`- takeScreenshot: ${shot}\n- tapOn: '${label}'\n`);
    }
  });

  it('reads the color without a fixed delay and retries until it matches', async () => {
    const colors = ['#FFAA2211', '#ff335577'];
    let reads = 0;
    const readColor = async () => colors[Math.min(reads++, 1)];
    expect(await waitForColor(readColor, '#FF335577', { intervalMs: 1 })).toBe('#ff335577');
    expect(reads).toBe(2);
    await expect(waitForColor(async () => '#ff000000', '#ff335577', { timeoutMs: 5, intervalMs: 1 })).rejects.toThrow(
      'native bg #ff000000 expected #ff335577',
    );
  });

  it('holds the viewer until it closes and rejects a close before verification', async () => {
    let emitClose;
    let removed = false;
    const gate = await createCloseGate({
      addListener: async (_, callback) => {
        emitClose = callback;
        return { remove: async () => (removed = true) };
      },
    });
    gate.assertOpen('verified');
    await expect(gate.waitForClose(5)).rejects.toThrow('not closed in time');
    const closed = gate.waitForClose();
    emitClose();
    await closed;
    expect(() => gate.assertOpen('verified')).toThrow('viewer closed before verified');
    await gate.release();
    expect(removed).toBe(true);
  });
});

describe('install-maestro', () => {
  const install = (version) => {
    // A stub curl serves a tiny distribution, so nothing is downloaded.
    const dist = join(dir, `dist-${version}`);
    chmodSync(write(join(dist, 'maestro/bin/maestro'), `#!/bin/sh\necho ${version}\n`), 0o755);
    write(join(dist, 'maestro/lib/maestro.jar'), version);
    const pack = spawnSync('zip', ['-qr', 'maestro.zip', 'maestro'], { cwd: dist });
    expect(pack.status).toBe(0);
    const sum = new Bun.CryptoHasher('sha256').update(readFileSync(join(dist, 'maestro.zip'))).digest('hex');
    write(join(dist, 'checksums_sha256.txt'), `${sum}  maestro.zip\n`);
    chmodSync(
      write(
        join(dir, 'bin/curl'),
        '#!/usr/bin/env bash\nwhile [[ $# -gt 0 ]]; do\n  [[ "$1" != -o ]] || out="$2"\n  url="$1"\n  shift\ndone\n' +
          'echo "$url" >> "$DIST/requests"\ncp "$DIST/${url##*/}" "$out"\n',
      ),
      0o755,
    );
    return run('bash', [join(root, 'scripts/ci/install-maestro.sh')], {
      PATH: `${join(dir, 'bin')}:${process.env.PATH}`,
      DIST: dist,
      MAESTRO_VERSION: version,
      GITHUB_PATH: join(dir, 'github-path'),
    });
  };

  it('keeps existing Maestro data, installs beside it and reuses the install', () => {
    const existing = ['.maestro/bin/maestro', '.maestro/lib/user.jar', '.maestro/tests/run/log', '.maestro/settings'];
    existing.forEach((file) => write(join(dir, file), 'user data'));

    for (const version of ['cli-1.0.0', 'cli-2.0.0', 'cli-2.0.0']) {
      expect(install(version)).toMatchObject({ status: 0 });
      const bin = join(dir, '.maestro/capgo', version, 'bin');
      expect(run(join(bin, 'maestro'), []).output).toBe(`${version}\n`);
      expect(readFileSync(join(dir, 'github-path'), 'utf8').trim().split('\n').at(-1)).toBe(bin);
      existing.forEach((file) => expect(readFileSync(join(dir, file), 'utf8')).toBe('user data'));
    }
    // Two assets for the first cli-2.0.0 run, none for the second.
    expect(readFileSync(join(dir, 'dist-cli-2.0.0/requests'), 'utf8').trim().split('\n')).toHaveLength(2);
  });

  it('refuses a version that would escape its own directory', () => {
    write(join(dir, '.maestro/settings'), 'user data');
    const result = run('bash', [join(root, 'scripts/ci/install-maestro.sh')], { MAESTRO_VERSION: '../..' });
    expect(result.status).toBe(1);
    expect(existsSync(join(dir, '.maestro/settings'))).toBe(true);
  });
});

describe('fix-android-namespace', () => {
  it('separates the app namespace from the plugin once and keeps the application id', () => {
    const gradle = write(
      join(dir, 'android/app/build.gradle'),
      'namespace = "app.capgo.pdfviewer"\napplicationId "app.capgo.pdfviewer"\n',
    );
    const manifest = write(join(dir, 'android/app/src/main/AndroidManifest.xml'), 'android:name=".MainActivity"');
    for (let i = 0; i < 2; i += 1) {
      expect(run('node', [join(root, 'example-app/scripts/fix-android-namespace.mjs'), dir]).status).toBe(0);
      expect(readFileSync(gradle, 'utf8')).toBe(
        'namespace = "app.capgo.pdfviewer.example"\napplicationId "app.capgo.pdfviewer"\n',
      );
      expect(readFileSync(manifest, 'utf8')).toBe('android:name="app.capgo.pdfviewer.MainActivity"');
    }
  });

  it('does nothing without an Android project', () => {
    expect(run('node', [join(root, 'example-app/scripts/fix-android-namespace.mjs'), dir]).status).toBe(0);
  });
});

describe('background color Maestro controls', () => {
  for (const flow of ['auto', 'fullscreen', 'relaunch']) {
    it(`scrolls to each ${flow} E2E button immediately before tapping it`, () => {
      const yaml = readFileSync(join(flowsDir, `background-color-${flow}.yaml`), 'utf8');
      const steps = Bun.YAML.parse(yaml.split('\n---\n')[1]);
      const taps = steps.filter((step) => step.tapOn?.startsWith('E2E '));
      expect(taps.length).toBeGreaterThan(0);
      for (const tap of taps) {
        const scroll = steps[steps.indexOf(tap) - 1].scrollUntilVisible;
        expect(scroll.element.text).toBe(tap.tapOn);
        expect(scroll.visibilityPercentage).toBe(100);
      }
    });
  }
});
