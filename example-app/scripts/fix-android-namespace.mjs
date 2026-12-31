/**
 * `cap add android` uses the appId as the app's Gradle namespace, and this app's id is also the plugin library's
 * namespace (app.capgo.pdfviewer), which breaks the manifest merge. Give the generated app its own namespace and keep
 * the application id. Runs after every `cap sync` (capacitor:sync:after) and changes nothing once applied.
 */
import { existsSync, readFileSync, writeFileSync } from 'node:fs';
import path from 'node:path';
import { fileURLToPath } from 'node:url';

const APP_ID = 'app.capgo.pdfviewer';
const NAMESPACE = `${APP_ID}.example`;

const exampleDir = process.argv[2] ?? path.dirname(path.dirname(fileURLToPath(import.meta.url)));
const gradlePath = path.join(exampleDir, 'android/app/build.gradle');
const manifestPath = path.join(exampleDir, 'android/app/src/main/AndroidManifest.xml');

const replaceInFile = (file, from, to) => {
  const before = readFileSync(file, 'utf8');
  const after = before.replace(from, to);
  if (after !== before) {
    writeFileSync(file, after);
  }
};

if (existsSync(gradlePath) && existsSync(manifestPath)) {
  replaceInFile(gradlePath, `namespace = "${APP_ID}"`, `namespace = "${NAMESPACE}"`);
  // MainActivity stays in the appId package, so the relative name would no longer resolve.
  replaceInFile(manifestPath, 'android:name=".MainActivity"', `android:name="${APP_ID}.MainActivity"`);
}
