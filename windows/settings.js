'use strict';
const fs = require('node:fs');
const path = require('node:path');
const { randomUUID } = require('node:crypto');

const deviceIdPattern = /^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/;

function openSettings(directory) {
  fs.mkdirSync(directory, { recursive: true });
  const identity = path.join(directory, 'device-id');
  const file = path.join(directory, 'preferences.json');
  function read() {
    try { return JSON.parse(fs.readFileSync(file, 'utf8')) || {}; } catch { return {}; }
  }
  let deviceId;
  try {
    fs.writeFileSync(identity, randomUUID(), { flag: 'wx' });
  } catch (error) {
    if (error.code !== 'EEXIST') throw error;
  }
  deviceId = fs.readFileSync(identity, 'utf8').trim();
  if (!deviceIdPattern.test(deviceId)) {
    deviceId = randomUUID();
    fs.writeFileSync(identity, deviceId);
  }
  function save(value) {
    const temporary = file + '.' + process.pid + '.tmp';
    fs.writeFileSync(temporary, JSON.stringify(value));
    fs.renameSync(temporary, file);
  }
  return {
    deviceId,
    network: () => read().network || '',
    saveNetwork: network => save({ ...read(), network }),
    preset: peer => deviceIdPattern.test(peer) ? read().presets?.[peer] ?? null : null,
    saveChoice(peer, key, value) {
      if (!deviceIdPattern.test(peer) || !['monitor', 'speaker'].includes(key) || typeof value !== 'boolean') return;
      const current = read(), presets = current.presets || {};
      save({ ...current, presets: { ...presets, [peer]: { ...presets[peer], [key]: value } } });
    }
  };
}
module.exports = { openSettings, deviceIdPattern };
