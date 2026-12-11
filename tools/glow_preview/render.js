// Renders the AR glow shader on a made-up room, to check how it looks without a phone:
//   node tools/glow_preview/render.js   (needs Playwright with Chromium)
// It copies the shader out of BackgroundRenderer.kt unchanged (only the camera sampler type differs in WebGL)
// and writes docs/glow-preview.png: plain picture, glow, glow with a pillar in front, unsure estimate,
// and a phone without depth (the pillar can't hide it).
const fs = require('fs');
const path = require('path');
const { chromium } = require('playwright');

const root = path.resolve(__dirname, '../..');
const kt = fs.readFileSync(path.join(root, 'app/src/main/java/app/signalvision/ui/ar/BackgroundRenderer.kt'), 'utf8');
const grab = name => {
  const m = kt.match(new RegExp('const val ' + name + ' = """([\\s\\S]*?)"""'));
  const lines = m[1].split('\n');
  const indent = Math.min(...lines.filter(l => l.trim()).map(l => l.match(/^ */)[0].length));
  return lines.map(l => l.slice(indent)).join('\n').trim();
};
const frag = grab('FRAGMENT').replace('#extension GL_OES_EGL_image_external : require\n', '').replace('samplerExternalOES', 'sampler2D');
fs.writeFileSync(path.join(__dirname, 'shaders.js'), 'const GLOW_FRAG=' + JSON.stringify(frag) + ';\nconst GLOW_VERT=' + JSON.stringify(grab('VERTEX')) + ';\n');

(async () => {
  const browser = await chromium.launch({ args: ['--use-gl=angle', '--use-angle=swiftshader', '--enable-unsafe-swiftshader'] });
  const page = await browser.newPage({ viewport: { width: 540, height: 1170 }, deviceScaleFactor: 1 });
  page.on('pageerror', e => console.error(e.message));
  const shots = [];
  for (const q of ['plain=1', '', 'occluder=1', 'wide=1', 'occluder=1&nodepth=1']) {
    await page.goto('file://' + path.join(__dirname, 'index.html') + '?' + q);
    await page.waitForFunction(() => document.title === 'done', null, { timeout: 15000 });
    shots.push((await page.screenshot()).toString('base64'));
  }
  // Side by side at half size.
  await page.setViewportSize({ width: 5 * 270 + 40, height: 585 });
  await page.setContent('<body style="margin:0;background:#000;display:flex;gap:10px">' +
    shots.map(s => `<img width="270" height="585" src="data:image/png;base64,${s}">`).join('') + '</body>');
  await page.screenshot({ path: path.join(root, 'docs/glow-preview.png') });
  await browser.close();
  fs.unlinkSync(path.join(__dirname, 'shaders.js'));
})();
