import { launch } from '/home/claude/tvweb/tests/e2e/browser.mjs';
const b = await launch(); const p = await b.newPage({ viewport: { width: 1920, height: 1080 } });
for (const [src, out, transp] of JSON.parse(process.argv[2])) {
  await p.goto('file:///tmp/vis/' + src); await p.waitForTimeout(400);
  await p.screenshot({ path: '/tmp/vis/' + out, omitBackground: !!transp });
}
await b.close();
