'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs');
const os = require('node:os');
const path = require('node:path');
const { randomUUID } = require('node:crypto');
const { openSettings } = require('./settings');

test('local presets survive a restart and each device has its own settings', () => {
  const directory = fs.mkdtempSync(path.join(os.tmpdir(), 'micam-settings-'));
  try {
    const first = openSettings(directory);
    const phoneA = randomUUID(), phoneB = randomUUID();
    first.saveNetwork('Wi-Fi');
    first.saveChoice(phoneA, 'monitor', true);
    first.saveChoice(phoneA, 'speaker', false);
    first.saveChoice(phoneB, 'speaker', true);

    const restarted = openSettings(directory);
    assert.equal(restarted.deviceId, first.deviceId);
    assert.equal(restarted.network(), 'Wi-Fi');
    assert.deepEqual(restarted.preset(phoneA), { monitor: true, speaker: false });
    assert.deepEqual(restarted.preset(phoneB), { speaker: true });
    assert.equal(restarted.preset(randomUUID()), null);
  } finally {
    fs.rmSync(directory, { recursive: true, force: true });
  }
});
