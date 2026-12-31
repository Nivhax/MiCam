'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const tls = require('node:tls');
const crypto = require('node:crypto');
const { EventEmitter, once } = require('node:events');
const { isPrivateIPv4, startPairing } = require('./pairing');
test('accepts private IPv4 and rejects public addresses', () => {
  for (const ip of ['10.0.0.1', '192.168.137.1', '172.16.0.1', '169.254.1.1']) assert.equal(isPrivateIPv4(ip), true);
  for (const ip of ['8.8.8.8', '127.0.0.1', '172.32.0.1', '999.1.2.3', 'example.com']) assert.equal(isPrivateIPv4(ip), false);
});
function exchange(code, secret, request = { type: "pair", secret }) {
  return new Promise((resolve, reject) => {
    const client = tls.connect({ host: code.host, port: code.port, rejectUnauthorized: false });
    client.setTimeout(5000, () => { client.destroy(); reject(new Error('timeout')); });
    client.on('error', error => { if (error.code === 'ECONNREFUSED') resolve(null); else reject(error); });
    client.on('secureConnect', () => {
      const fp = new crypto.X509Certificate(client.getPeerCertificate().raw).fingerprint256.replaceAll(':', '').toLowerCase();
      if (fp !== code.fp) { client.destroy(); reject(new Error('pin mismatch')); return; }
      client.write(JSON.stringify({ ...request, name: 'Test phone' }) + '\n');
    });
    client.once('data', data => { resolve(data.toString()); client.destroy(); });
    client.once('close', () => resolve(null));
  });
}
test('rejects bad secret and requires approval over pinned TLS', async () => {
  let controller, approvals = 0;
  const code = await new Promise(resolve => {
    controller = startPairing('127.0.0.1', { ready: value => resolve(JSON.parse(Buffer.from(value.slice(7), 'base64url'))), approve: async () => { approvals++; return true; }, status: () => {} }, true);
  });
  try {
    assert.equal(await exchange(code, '0'.repeat(64)), null);
    assert.equal(approvals, 0);
    await new Promise(resolve => setTimeout(resolve, 100));
    assert.match(await exchange(code, code.secret), /approved/);
    assert.equal(approvals, 1);
    assert.equal(await exchange(code, code.secret), null);
  } finally { controller.stop(); }
});
test('pin mismatch never sends secret and denial closes connection', async () => {
  let controller, approvals = 0;
  const code = await new Promise(resolve => {
    controller = startPairing('127.0.0.1', { ready: value => resolve(JSON.parse(Buffer.from(value.slice(7), 'base64url'))), approve: async () => { approvals++; return false; }, status: () => {} }, true);
  });
  try {
    await assert.rejects(exchange({ ...code, fp: '0'.repeat(64) }, code.secret), /pin mismatch/);
    assert.equal(approvals, 0);
    await new Promise(resolve => setTimeout(resolve, 100));
    assert.equal(await exchange(code, code.secret), null);
    assert.equal(approvals, 1);
  } finally { controller.stop(); }
});
test('disconnect cancels pending approval', async () => {
  let controller, allow, notify;
  const entered = new Promise(resolve => { notify = resolve; });
  const code = await new Promise(resolve => {
    controller = startPairing('127.0.0.1', {
      ready: value => resolve(JSON.parse(Buffer.from(value.slice(7), 'base64url'))),
      approve: () => new Promise(resolve => { allow = resolve; notify(); }),
      status: () => {}
    }, true);
  });
  try {
    const result = exchange(code, code.secret);
    await entered;
    controller.stop();
    allow(true);
    assert.equal(await result, null);
  } finally { controller.stop(); }
});

test('six-digit pairing is limited without disabling the full code', async () => {
  let controller, approvals = 0;
  const { code, pin } = await new Promise(resolve => {
    controller = startPairing('127.0.0.1', {
      enablePin: true,
      ready: (value, endpoint) => resolve({
        code: JSON.parse(Buffer.from(value.slice(7), 'base64url')),
        pin: endpoint.pin
      }),
      approve: async () => { approvals++; return false; },
      status: () => {}
    }, true);
  });
  try {
    assert.match(pin, /^[0-9]{6}$/);
    const wrong = pin === '000000' ? '000001' : '000000';
    for (const supplied of [wrong, pin, wrong, wrong, wrong, pin]) {
      await exchange(code, null, { type: 'pair-pin', pin: supplied });
    }
    assert.equal(approvals, 1);
    await exchange(code, code.secret);
    assert.equal(approvals, 2);
  } finally { controller.stop(); }
});

test('an approved phone can reconnect with its session token without another approval', { timeout: 5000 }, async () => {
  let controller, approvals = 0;
  const reconnectStates = new EventEmitter();
  const windowsId = crypto.randomUUID(), phoneId = crypto.randomUUID();
  const peers = [];
  const code = await new Promise(resolve => {
    controller = startPairing('127.0.0.1', {
      ready: value => resolve(JSON.parse(Buffer.from(value.slice(7), 'base64url'))),
      approve: async () => { approvals++; return true; },
      connected: (_socket, _onPong, peer, controls, rotation, mic, power) => peers.push([peer, controls, rotation, mic, power]),
      deviceId: windowsId,
      camera: true,
      status: value => {
        if (value.startsWith('Connection lost')) reconnectStates.emit('waiting');
      }
    }, true);
  });
  try {
    const waiting = once(reconnectStates, 'waiting');
    const initial = JSON.parse(await exchange(code, null, { type: 'pair', secret: code.secret, reconnect: true, deviceId: phoneId, cameraControls: true, cameraRotation: true, microphoneControl: true, cameraPower: true }));
    assert.match(initial.resumeToken, /^[0-9a-f]{64}$/);
    await waiting;
    const wrong = initial.resumeToken.replace(/^./, digit => digit === 'a' ? 'b' : 'a');
    assert.equal(await exchange(code, null, { type: 'resume', token: wrong }), null);
    const recovered = JSON.parse(await exchange(code, null, { type: 'resume', token: initial.resumeToken }));
    assert.equal(recovered.type, 'approved');
    assert.equal(recovered.deviceId, windowsId);
    assert.equal(recovered.cameraControls, true);
    assert.equal(recovered.cameraRotation, true);
    assert.equal(recovered.microphoneControl, true);
    assert.equal(recovered.cameraPower, true);
    assert.deepEqual(peers, [[phoneId, true, true, true, true], [phoneId, true, true, true, true]]);
    assert.equal(recovered.resumeToken, initial.resumeToken);
    assert.equal(approvals, 1);
  } finally { controller.stop(); }
});

test('compact QR carries the full TLS pin and pairing secret', async () => {
  let controller;
  const { legacy, qr } = await new Promise(resolve => {
    controller = startPairing('127.0.0.1', {
      ready: (code, endpoint) => resolve({
        legacy: JSON.parse(Buffer.from(code.slice(7), 'base64url')),
        qr: endpoint.qr
      }),
      approve: async () => true, status: () => {}
    }, true);
  });
  try {
    assert.match(qr, /^MiCam2:[A-Za-z0-9_-]{94}$/);
    const payload = Buffer.from(qr.slice(7), 'base64url');
    const decoded = {
      host: Array.from(payload.subarray(0, 4)).join('.'),
      port: payload.readUInt16BE(4),
      fp: payload.subarray(6, 38).toString('hex'),
      secret: payload.subarray(38).toString('hex')
    };
    assert.deepEqual(decoded, { host: legacy.host, port: legacy.port, fp: legacy.fp, secret: legacy.secret });
    assert.match(await exchange(decoded, decoded.secret), /approved/);
  } finally { controller.stop(); }
});
