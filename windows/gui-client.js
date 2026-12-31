'use strict';
// Manual local GUI harness. Pairing code is read from stdin and never logged.
const tls = require('node:tls'), crypto = require('node:crypto');
let code = '';
process.stdin.setEncoding('utf8');
process.stdin.on('data', chunk => { code += chunk; });
process.stdin.on('end', () => {
  try {
    code = code.trim(); if (!code.startsWith('MiCam1:')) throw new Error('Invalid code');
    const data = JSON.parse(Buffer.from(code.slice(7), 'base64url').toString('utf8')); code = '';
    const socket = tls.connect({ host: data.host, port: data.port, rejectUnauthorized: false }, () => {
      const cert = socket.getPeerCertificate().raw, actual = crypto.createHash('sha256').update(cert).digest('hex');
      if (actual !== data.fp) { console.log('Pin mismatch'); socket.destroy(); return; }
      socket.write(JSON.stringify({ type: 'pair', secret: data.secret, name: 'Local test client' }) + '\n'); data.secret = '';
    });
    let pending = '', frames = 0;
    socket.setEncoding('utf8');
    socket.on('data', chunk => {
      pending += chunk; let i;
      while ((i = pending.indexOf('\n')) >= 0) {
        const line = pending.slice(0, i); pending = pending.slice(i + 1); const msg = JSON.parse(line);
        if (msg.type === 'approved') console.log('Approved');
        if (msg.type === 'speaker-start') console.log('Speaker start: ' + msg.rate + ' Hz');
        if (msg.type === 'speaker-pcm' && ++frames === 1) console.log('First PCM frame: ' + Buffer.from(msg.data, 'base64').length + ' bytes');
        if (msg.type === 'speaker-stop') { console.log('Speaker stop, frames: ' + frames); socket.end(); }
      }
    });
    socket.on('error', e => console.log('Connection error: ' + e.code));
    socket.on('close', () => process.exit(0));
    setTimeout(() => { console.log('Timeout, frames: ' + frames); socket.destroy(); }, 60000).unref();
  } catch (_) { console.log('Invalid test code'); }
});
