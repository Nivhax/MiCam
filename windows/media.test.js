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

test('camera chunks carry a larger JPEG without blocking interleaved microphone frames', () => {
  const s = socket(), mic = [], camera = [];
  attachMicrophone(s, kind => mic.push(kind), (kind, value) => camera.push([kind, value]));
  const metadata = { rotation: 90, width: 1920, height: 1080, quality: 1080, front: true };
  s.emit('data', start + line({ type: 'camera-start', ...metadata }));
  const jpeg = Buffer.concat([Buffer.from([255, 216, 255]), Buffer.alloc(26000)]).toString('base64');
  for (let offset = 0; offset < jpeg.length; offset += 12288) {
    const end = Math.min(offset + 12288, jpeg.length);
    const packet = line({ type: 'camera-chunk', index: offset / 12288, last: end === jpeg.length, data: jpeg.slice(offset, end) });
    s.emit('data', packet.slice(0, 4096));
    s.emit('data', packet.slice(4096) + line({ type: 'pcm', data }));
  }
  assert.deepEqual(camera, [['start', metadata], ['frame', jpeg]]);
  assert.deepEqual(mic, ['start', 'pcm', 'pcm', 'pcm']);
  assert.equal(s.destroyed, false);
});

test('an out-of-order camera chunk closes the stream without displaying an incomplete image', () => {
  const s = socket(), camera = [];
  attachMicrophone(s, () => {}, kind => camera.push(kind));
  s.emit('data', line({ type: 'camera-start', rotation: 0 }));
  s.emit('data', line({ type: 'camera-chunk', index: 1, last: true, data: 'AAAA' }));
  assert.equal(s.destroyed, true);
  assert.deepEqual(camera, ['start', 'stop']);
});

test('coalesced HD camera data keeps the session alive when individual messages are bounded', () => {
  const s = socket(), camera = [];
  let activity = 0;
  attachMicrophone(s, () => {}, (kind, data) => camera.push([kind, data]), () => activity++);
  const jpeg = Buffer.concat([Buffer.from([255, 216, 255]), Buffer.alloc(90000)]).toString('base64');
  const lines = [line({ type: 'camera-start', rotation: 0 })];
  for (let offset = 0; offset < jpeg.length; offset += 12288) {
    const end = Math.min(offset + 12288, jpeg.length);
    lines.push(line({ type: 'camera-chunk', index: offset / 12288, last: end === jpeg.length, data: jpeg.slice(offset, end) }));
  }
  const delivery = lines.join('');
  assert.ok(delivery.length > 65536);
  s.emit('data', delivery);
  assert.deepEqual(camera, [['start', 0], ['frame', jpeg]]);
  assert.equal(activity, lines.length);
  assert.equal(s.destroyed, false);
});

test('Android JSON slash escaping does not disconnect a streaming phone', () => {
  const s = socket(), camera = [];
  attachMicrophone(s, () => {}, (kind, value) => camera.push([kind, value]));
  const jpeg = Buffer.concat([Buffer.from([255, 216, 255]), Buffer.alloc(12000, 255)]).toString('base64');
  const androidLine = message => line(message).replaceAll('/', '\\/');
  s.emit('data', line({ type: 'camera-start', rotation: 0 }));
  for (let offset = 0; offset < jpeg.length; offset += 12288) {
    const end = Math.min(offset + 12288, jpeg.length);
    const packet = androidLine({ type: 'camera-chunk', index: offset / 12288, last: end === jpeg.length, data: jpeg.slice(offset, end) });
    const middle = Math.floor(packet.length * 0.7);
    s.emit('data', packet.slice(0, middle));
    s.emit('data', packet.slice(middle));
  }
  assert.equal(camera.length, 2);
  assert.equal(camera[1][0], 'frame');
  assert.ok(camera[1][1] === jpeg);
  assert.equal(s.destroyed, false);
});

test('a rotation update can arrive between camera chunks without interrupting the stream', () => {
  const s = socket(), events = [];
  attachMicrophone(s, () => {}, (kind, value) => events.push([kind, value]));
  const jpeg = '/9j/' + 'A'.repeat(16380);
  s.emit('data', line({ type: 'camera-start', rotation: 0 }));
  s.emit('data', line({ type: 'camera-chunk', index: 0, last: false, data: jpeg.slice(0, 12288) }));
  s.emit('data', line({ type: 'camera-rotation', rotation: 90 }));
  s.emit('data', line({ type: 'camera-chunk', index: 1, last: true, data: jpeg.slice(12288) }));
  assert.deepEqual(events.map(([kind]) => kind), ['start', 'rotation', 'frame']);
  assert.equal(events[1][1], 90);
  assert.equal(s.destroyed, false);
});

test('phone can report a microphone permission refusal without dropping its session', () => {
  const s = socket(), events = [];
  attachMicrophone(s, (kind, value) => events.push([kind, value]));
  s.emit('data', line({ type: 'mic-request-error', reason: 'permission' }));
  s.emit('data', start + line({ type: 'pcm', data }) + line({ type: 'mic-stop' }));
  assert.deepEqual(events, [['error', 'permission'], ['start', undefined], ['pcm', data], ['stop', undefined]]);
  assert.equal(s.destroyed, false);
});

test('phone can report a camera permission refusal without dropping its session', () => {
  const s = socket(), events = [];
  attachMicrophone(s, () => {}, (kind, value) => events.push([kind, value]));
  s.emit('data', line({ type: 'camera-request-error', reason: 'permission' }));
  s.emit('data', line({ type: 'camera-start', rotation: 0 }) + line({ type: 'camera-stop' }));
  assert.deepEqual(events, [['error', 'permission'], ['start', 0], ['stop', undefined]]);
  assert.equal(s.destroyed, false);
});
