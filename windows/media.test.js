'use strict';
const { test } = require('node:test');
const assert = require('node:assert/strict');
const { EventEmitter } = require('node:events');
const { attachMicrophone } = require('./media');
function socket() {
  const s = new EventEmitter(); s.destroyed = false;
  s.destroy = () => { s.destroyed = true; s.emit('close'); };
  return s;
}
const line = value => JSON.stringify(value) + '\n';
const start = line({ type: 'mic-start', rate: 16000, channels: 1, format: 's16le' });
const data = Buffer.alloc(640, 12).toString('base64');
test('fragmented and coalesced frames are ordered', () => {
  const s = socket(), seen = []; attachMicrophone(s, (kind, value) => seen.push([kind, value]));
  s.emit('data', start.slice(0, 7));
  s.emit('data', start.slice(7) + line({ type: 'pcm', data }) + line({ type: 'mic-stop' }));
  assert.deepEqual(seen, [['start', undefined], ['pcm', data], ['stop', undefined]]);
  assert.equal(s.destroyed, false);
});
test('bad or out-of-order input closes the stream', () => {
  for (const input of [line({ type: 'pcm', data }), 'x'.repeat(2049), start + line({ type: 'pcm', data: 'AA=' }), start + line({ type: 'mic-start' })]) {
    const s = socket(); attachMicrophone(s, () => {}); s.emit('data', input); assert.equal(s.destroyed, true);
  }
});
test('closing an active session emits stop exactly once', () => {
  const s = socket(), seen = []; attachMicrophone(s, kind => seen.push(kind));
  s.emit('data', start); s.destroy(); s.emit('close');
  assert.deepEqual(seen, ['start', 'stop']);
});
test('excessive PCM burst is rejected', () => {
  const s = socket(); attachMicrophone(s, () => {}); s.emit('data', start);
  for (let i = 0; i < 110 && !s.destroyed; i++) s.emit('data', line({ type: 'pcm', data }));
  assert.equal(s.destroyed, true);
});

test('camera frames can be interleaved with microphone frames and stop on disconnect', () => {
  const s = socket(), mic = [], camera = [];
  attachMicrophone(s, kind => mic.push(kind), (kind, value) => camera.push([kind, value]));
  const jpeg = Buffer.concat([Buffer.from([0xff, 0xd8, 0xff]), Buffer.alloc(12000)]).toString('base64');
  const frame = line({ type: 'camera-frame', data: jpeg });
  s.emit('data', start + line({ type: 'camera-start', rotation: 90 }) + frame.slice(0, 4000));
  s.emit('data', frame.slice(4000) + line({ type: 'pcm', data }));
  s.destroy();
  assert.deepEqual(mic, ['start', 'pcm', 'stop']);
  assert.deepEqual(camera, [['start', 90], ['frame', jpeg], ['stop', undefined]]);
});
