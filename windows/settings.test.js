'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { openSettings } = require('./settings');

test('the device identity and preferred network survive a restart', () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'micam-settings-'));
  try {
    const first = openSettings(directory);
    first.saveNetwork('Wi-Fi');
    const restarted = openSettings(directory);
    assert.equal(restarted.deviceId, first.deviceId);
    assert.equal(restarted.network(), 'Wi-Fi');
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});
