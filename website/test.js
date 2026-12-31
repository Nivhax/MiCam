const fs = require('node:fs');
const path = require('node:path');
const assert = require('node:assert/strict');
const files = fs.readdirSync(__dirname).filter(f => f.endsWith('.html'));
assert.equal(files.length, 8);
for (const file of files) {
  const html = fs.readFileSync(path.join(__dirname, file), 'utf8');
  assert.match(html, /<html lang="en">/);
  assert.match(html, /<meta name="viewport"/);
  assert.match(html, /<h1>/);
  for (const match of html.matchAll(/(?:href|src)="([^"]+)"/g)) {
    assert.ok(fs.existsSync(path.join(__dirname, match[1])), `${file}: missing ${match[1]}`);
  }
}
console.log(`Checked ${files.length} pages and all local links`);
