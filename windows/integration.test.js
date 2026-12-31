'use strict';
const test = require('node:test');
const assert = require('node:assert/strict');
const tls = require('node:tls');
const crypto = require('node:crypto');
const { once } = require('node:events');
const { startPairing } = require('./pairing');
const { attachMicrophone } = require('./media');
test('approved TLS session delivers PCM and stops on disconnect', { timeout: 5000 }, async () => {
  let controller, client, onPcm, onStop;
  const events = [];
  const pcmReceived = new Promise(resolve => { onPcm = resolve; });
  const stopped = new Promise(resolve => { onStop = resolve; });
  const code = await new Promise(resolve => {
    controller = startPairing('127.0.0.1', {
      ready: value => resolve(JSON.parse(Buffer.from(value.slice(7), 'base64url'))),
      approve: async () => true,
      status: () => {},
      connected: socket => attachMicrophone(socket, (kind, data) => {
        events.push(kind);
        if (kind === 'pcm') onPcm(data);
        if (kind === 'stop') onStop();
      })
    }, true);
  });
  try {
    client = tls.connect({ host: code.host, port: code.port, rejectUnauthorized: false });
    await once(client, 'secureConnect');
    assert.equal(crypto.createHash('sha256').update(client.getPeerCertificate().raw).digest('hex'), code.fp);
    const approval = new Promise((resolve, reject) => {
      let reply = '';
      const receive = chunk => { reply += chunk; if (reply.includes('\n')) { client.off('data', receive); resolve(JSON.parse(reply.split('\n')[0])); } };
      client.on('data', receive); client.once('error', reject);
    });
    client.write(JSON.stringify({ type: 'pair', secret: code.secret, name: 'simulated phone' }) + '\n');
    assert.equal((await approval).type, 'approved');
    const pcm = Buffer.from([0, 0, 255, 127]).toString('base64');
    client.write(JSON.stringify({ type: 'mic-start', rate: 16000, channels: 1, format: 's16le' }) + '\n' + JSON.stringify({ type: 'pcm', data: pcm }) + '\n');
    assert.equal(await pcmReceived, pcm);
    client.destroy();
    await stopped;
    assert.deepEqual(events, ['start', 'pcm', 'stop']);
  } finally { client?.destroy(); controller.stop(); }
});
