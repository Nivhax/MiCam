'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const tls = require('node:tls');
const crypto = require('node:crypto');
const { isPrivateIPv4, startPairing } = require('./pairing');
test('accepts private IPv4 and rejects public addresses', () => {
  for (const ip of ['10.0.0.1', '192.168.137.1', '172.16.0.1', '169.254.1.1']) assert.equal(isPrivateIPv4(ip), true);
  for (const ip of ['8.8.8.8', '127.0.0.1', '172.32.0.1', '999.1.2.3', 'example.com']) assert.equal(isPrivateIPv4(ip), false);
});
function exchange(code, secret, request = { type: "pair", secret }) {
  return new Promise((resolve, reject) => {
    const client = tls.connect({ host: code.host, port: code.port, rejectUnauthorized: false });
    client.setTimeout(5000, () => { client.destroy(); reject(new Error('timeout')); });
    client.on('error', reject);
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
