import type { CapacitorConfig } from '@capacitor/cli';

import pkg from './package.json';

// Maestro runs must test the bundled web assets, so a live update must not replace them.
const isMaestroRun = process.env.CAPGO_MAESTRO_E2E === '1';

const config: CapacitorConfig = {
  appId: 'app.capgo.pdfviewer',
  appName: '@capgo/capacitor-pdf-viewer',
  webDir: 'dist',
  plugins: {
    CapacitorUpdater: {
      appId: 'app.capgo.pdfviewer',
      autoUpdate: !isMaestroRun,
      autoSplashscreen: !isMaestroRun,
      directUpdate: isMaestroRun ? 'never' : 'always',
      defaultChannel: 'production',
      version: pkg.version,
    },
  },
};

export default config;
