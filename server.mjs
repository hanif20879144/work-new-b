import http from 'node:http';
import fs from 'node:fs';
import path from 'node:path';

const PORT = 3000;
const HOST = '0.0.0.0';
const ROOT = process.cwd();

function readJsonSafe(relPath) {
  try {
    const full = path.join(ROOT, relPath);
    if (!fs.existsSync(full)) return null;
    return JSON.parse(fs.readFileSync(full, 'utf8').replace(/^\uFEFF/, ''));
  } catch {
    return null;
  }
}

function getStatus() {
  const app = readJsonSafe('app.json') || {};
  const admob = readJsonSafe('admob.json') || {};
  const gameDir = path.join(ROOT, 'game');
  const gameZips = fs.existsSync(gameDir)
    ? fs.readdirSync(gameDir).filter((f) => f.toLowerCase().endsWith('.zip'))
    : [];
  const hasGoogleServices = fs.existsSync(path.join(ROOT, 'google-services.json'));
  const hasKeystore = fs.existsSync(path.join(ROOT, 'keystore', 'release.jks'));
  const hasIcon = fs.existsSync(path.join(ROOT, 'icon.png'));
  const hasFcmService = fs.existsSync(
    path.join(ROOT, 'builder', 'android', 'java', 'DailyDropMessagingService.java')
  );
  const hasNativeBridge = fs.existsSync(
    path.join(ROOT, 'builder', 'android', 'java', 'GameBridgeNative.java')
  );
  const hasCustomTabs = fs.existsSync(path.join(ROOT, 'builder', 'bridge.js'));

  return {
    appName: app.appName || 'Unknown App',
    packageId: app.packageId || 'unset',
    versionName: app.versionName || '1.0.0',
    versionCode: app.versionCode ?? 1,
    backgroundColor: app.backgroundColor || '#0E1330',
    testAds: admob.testAds !== false,
    gameZips,
    checks: {
      googleServicesJson: hasGoogleServices,
      gameZipUploaded: gameZips.length > 0,
      keystorePresent: hasKeystore,
      iconPresent: hasIcon,
      fcmServiceReady: hasFcmService,
      nativeBridgeReady: hasNativeBridge,
      bridgeJsReady: hasCustomTabs,
    },
  };
}

function esc(value) {
  return String(value ?? '')
    .replaceAll('&', '&amp;')
    .replaceAll('<', '&lt;')
    .replaceAll('>', '&gt;')
    .replaceAll('"', '&quot;')
    .replaceAll("'", '&#39;');
}

function renderHtml(status) {
  const row = (label, ok, detail) => `
    <tr>
      <td>${esc(label)}</td>
      <td class="detail">${esc(detail)}</td>
      <td class="state ${ok ? 'ok' : 'warn'}">${ok ? 'Ready' : 'Action needed'}</td>
    </tr>`;

  return `<!doctype html>
<html lang="en">
<head>
  <meta charset="UTF-8" />
  <meta name="viewport" content="width=device-width, initial-scale=1.0" />
  <title>${esc(status.appName)} — Android Builder</title>
  <style>
    * { box-sizing: border-box; }
    body {
      margin: 0;
      font-family: -apple-system, BlinkMacSystemFont, "Segoe UI", Roboto, sans-serif;
      background: #f5f4fa;
      color: #1a1630;
      padding: 32px 16px;
    }
    .wrap {
      max-width: 760px;
      margin: 0 auto;
    }
    header {
      background: #6C3CF0;
      color: #fff;
      padding: 24px 28px;
      border-radius: 14px;
      margin-bottom: 20px;
    }
    header h1 { margin: 0 0 6px; font-size: 22px; }
    header p { margin: 0; opacity: 0.9; font-size: 14px; }
    section {
      background: #fff;
      border: 1px solid #e4e1f0;
      border-radius: 12px;
      padding: 20px 24px;
      margin-bottom: 16px;
    }
    h2 { margin: 0 0 14px; font-size: 15px; color: #3d3560; }
    .meta {
      display: grid;
      grid-template-columns: repeat(auto-fit, minmax(160px, 1fr));
      gap: 12px;
    }
    .meta div {
      background: #f8f7fc;
      border: 1px solid #ece9f6;
      border-radius: 8px;
      padding: 10px 12px;
    }
    .meta span { display: block; font-size: 11px; color: #6b638f; text-transform: uppercase; letter-spacing: 0.04em; }
    .meta strong { display: block; font-size: 14px; margin-top: 4px; word-break: break-all; }
    table { width: 100%; border-collapse: collapse; font-size: 14px; }
    td { padding: 10px 6px; border-bottom: 1px solid #efedf7; vertical-align: top; }
    tr:last-child td { border-bottom: none; }
    td.detail { color: #5b537a; font-size: 13px; }
    td.state { text-align: right; font-weight: 600; white-space: nowrap; }
    td.ok { color: #16794f; }
    td.warn { color: #b45309; }
    code {
      background: #f1eefb;
      padding: 2px 6px;
      border-radius: 5px;
      font-size: 12px;
      color: #4c23bd;
    }
    ol { margin: 0; padding-left: 18px; font-size: 14px; line-height: 1.7; color: #332d4f; }
  </style>
</head>
<body>
  <div class="wrap">
    <header>
      <h1>${esc(status.appName)} — Android Builder</h1>
      <p>GitHub Actions APK &amp; AAB builder with AdMob, Firebase Cloud Messaging, and Chrome Custom Tabs.</p>
    </header>

    <section>
      <h2>App Configuration (<code>app.json</code>)</h2>
      <div class="meta">
        <div><span>App Name</span><strong>${esc(status.appName)}</strong></div>
        <div><span>Package ID</span><strong>${esc(status.packageId)}</strong></div>
        <div><span>Version</span><strong>${esc(status.versionName)} (${esc(status.versionCode)})</strong></div>
        <div><span>AdMob Mode</span><strong>${status.testAds ? 'Test Ads' : 'Live Ads'}</strong></div>
      </div>
    </section>

    <section>
      <h2>Build Readiness</h2>
      <table>
        ${row('Game ZIP', status.checks.gameZipUploaded, status.gameZips.length ? status.gameZips.join(', ') : 'Upload your AI Studio ZIP into game/')}
        ${row('Firebase Config', status.checks.googleServicesJson, status.checks.googleServicesJson ? 'google-services.json found in repo root' : 'Commit google-services.json to repo root (must match packageId)')}
        ${row('FCM Push Service', status.checks.fcmServiceReady, 'builder/android/java/DailyDropMessagingService.java')}
        ${row('Native Bridge & Custom Tabs', status.checks.nativeBridgeReady && status.checks.bridgeJsReady, 'builder/android/java/GameBridgeNative.java + builder/bridge.js')}
        ${row('App Icon', status.checks.iconPresent, status.checks.iconPresent ? 'icon.png found' : 'Optional: upload 1024x1024 icon.png')}
        ${row('Signing Keystore', status.checks.keystorePresent, status.checks.keystorePresent ? 'keystore/release.jks present' : 'Will be generated on first GitHub Actions build')}
      </table>
    </section>

    <section>
      <h2>Next Steps</h2>
      <ol>
        <li>Update <code>packageId</code> in <code>app.json</code> to match your Firebase Android app package name.</li>
        <li>Download <code>google-services.json</code> from Firebase Console and commit it to the root of this private repo.</li>
        <li>Update <code>src/bridge.ts</code> inside your web app ZIP with the mock notification &amp; <code>openLink</code> methods.</li>
        <li>Run <strong>Actions &rarr; Build App &rarr; Run workflow</strong> in GitHub to build your signed APK and AAB.</li>
      </ol>
    </section>
  </div>
</body>
</html>`;
}

const server = http.createServer((req, res) => {
  const urlPath = (req.url || '/').split('?')[0];
  if (urlPath === '/api/status') {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end(JSON.stringify(getStatus(), null, 2));
    return;
  }
  if (urlPath === '/health') {
    res.writeHead(200, { 'Content-Type': 'application/json; charset=utf-8' });
    res.end('{"ok":true}');
    return;
  }
  const html = renderHtml(getStatus());
  res.writeHead(200, { 'Content-Type': 'text/html; charset=utf-8' });
  res.end(html);
});

server.listen(PORT, HOST, () => {
  console.log(`Android Builder preview running on http://${HOST}:${PORT}`);
});
