/** Page zoom while E2E runs: half the fit width leaves a quarter of the viewer as background on each side. */
export const E2E_MARGIN_ZOOM = 0.5;

const sleep = (ms) => new Promise((resolve) => setTimeout(resolve, ms));

/** Poll `readColor` until it reports `expected`, with no fixed delay before the first read. */
export const waitForColor = async (readColor, expected, { timeoutMs = 5000, intervalMs = 50 } = {}) => {
  const want = expected.trim().toLowerCase();
  const deadline = Date.now() + timeoutMs;
  for (;;) {
    const got = (await readColor()).trim().toLowerCase();
    if (got === want) {
      return got;
    }
    if (Date.now() >= deadline) {
      throw new Error(`native bg ${got} expected ${want}`);
    }
    await sleep(intervalMs);
  }
};

/** Track the viewer's `close` event from before it opens, so a tap on Close can't be missed or come too early. */
export const createCloseGate = async (viewer) => {
  let closed = false;
  let notifyClosed;
  const closedPromise = new Promise((resolve) => {
    notifyClosed = resolve;
  });
  const listener = await viewer.addListener('close', () => {
    closed = true;
    notifyClosed();
  });
  return {
    assertOpen(milestone) {
      if (closed) {
        throw new Error(`viewer closed before ${milestone}`);
      }
    },
    async waitForClose(timeoutMs = 60_000) {
      let timer;
      const timeout = new Promise((_, reject) => {
        timer = setTimeout(() => reject(new Error('viewer was not closed in time')), timeoutMs);
      });
      try {
        await Promise.race([closedPromise, timeout]);
      } finally {
        clearTimeout(timer);
      }
    },
    release: () => listener.remove(),
  };
};
