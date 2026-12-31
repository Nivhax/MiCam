'use strict';
const tls = require('node:tls');
const crypto = require('node:crypto');
const forge = require('node-forge');
function isPrivateIPv4(ip) {
  if (!/^\d{1,3}(\.\d{1,3}){3}$/.test(ip)) return false;
  const n = ip.split('.').map(Number);
  return n.every(x => x >= 0 && x <= 255) && (n[0] === 10 || (n[0] === 172 && n[1] >= 16 && n[1] <= 31) || (n[0] === 192 && n[1] === 168) || (n[0] === 169 && n[1] === 254));
}
function identity() {
  const keys = forge.pki.rsa.generateKeyPair(2048);
  const cert = forge.pki.createCertificate();
  cert.publicKey = keys.publicKey;
  cert.serialNumber = crypto.randomBytes(16).toString('hex');
  cert.validity.notBefore = new Date(Date.now() - 60000);
  cert.validity.notAfter = new Date(Date.now() + 86400000);
  const name = [{ name: 'commonName', value: 'MiCam local session' }];
  cert.setSubject(name); cert.setIssuer(name);
  cert.sign(keys.privateKey, forge.md.sha256.create());
  const pem = forge.pki.certificateToPem(cert);
  const fp = new crypto.X509Certificate(pem).fingerprint256.replaceAll(':', '').toLowerCase();
  return { cert: pem, key: forge.pki.privateKeyToPem(keys.privateKey), fp };
}
function startPairing(host, { ready, approve, status, camera = false, enablePin = false, connected = () => {} }, allowLoopback = false) {
  if (!isPrivateIPv4(host) && !(allowLoopback && host === '127.0.0.1')) throw new Error('Select a private IPv4 interface');
  const id = identity(), secret = crypto.randomBytes(32), expires = Date.now() + 120000;
  const pin = enablePin ? String(crypto.randomInt(1000000)).padStart(6, '0') : null;
  let pinAttempts = 0;
  let used = false, pending = false, stopped = false;
  const sockets = new Set();
  const server = tls.createServer({ key: id.key, cert: id.cert, minVersion: 'TLSv1.2', handshakeTimeout: 10000 }, socket => {
    socket.setNoDelay(true);
    socket.setKeepAlive(true, 10000);
    sockets.add(socket);
    socket.on('error', () => {});
    socket.on('close', () => { sockets.delete(socket); });
    if (used || pending || stopped || Date.now() > expires) { socket.destroy(); return; }
    pending = true;
    socket.setTimeout(15000, () => socket.destroy());
    socket.once('close', () => { pending = false; });
    let input = '';
    socket.setEncoding('utf8');
    const onData = async chunk => {
      input += chunk;
      if (input.length > 2048) { socket.destroy(); return; }
      const end = input.indexOf('\n');
      if (end < 0) return;
      socket.removeListener('data', onData);
      let request;
      try { request = JSON.parse(input.slice(0, end)); } catch { socket.destroy(); return; }
      if (!request || typeof request !== 'object') { socket.destroy(); return; }
      const supplied = typeof request.secret === 'string' && /^[0-9a-f]{64}$/.test(request.secret) ? Buffer.from(request.secret, 'hex') : Buffer.alloc(0);
      let authorized = request.type === 'pair' && supplied.length === secret.length &&
        crypto.timingSafeEqual(supplied, secret);
      if (request.type === 'pair-pin' && pin !== null && pinAttempts < 5) {
        pinAttempts++;
        authorized = typeof request.pin === 'string' && /^[0-9]{6}$/.test(request.pin) &&
          crypto.timingSafeEqual(Buffer.from(request.pin), Buffer.from(pin));
      }
      if (!authorized || Date.now() > expires) { socket.destroy(); return; }
      const name = String(request.name || 'Android device').replace(/[^\w .-]/g, '').slice(0, 40) || 'Android device';
      socket.setTimeout(60000, () => socket.destroy());
      let ok = false;
      try { ok = await approve(name); } catch {}
      if (!ok || stopped || socket.destroyed || Date.now() > expires) { socket.destroy(); return; }
      used = true; secret.fill(0); socket.setTimeout(0); socket.once('close', () => status('Disconnected'));
      try { connected(socket); } catch { socket.destroy(); return; }
      socket.write(JSON.stringify({ type: 'approved', camera }) + '\n');
      status('Connected to ' + name);
    };
    socket.on('data', onData);
  });
  server.maxConnections = 4;
  server.on('tlsClientError', () => {});
  server.on('error', () => status('Listener error'));
  server.listen(0, host, () => {
    if (stopped) return;
    const code = { host, port: server.address().port, fp: id.fp, secret: secret.toString('hex'), expires };
    ready('MiCam1:' + Buffer.from(JSON.stringify(code)).toString('base64url'), {
      host, port: code.port, fingerprint: id.fp, pin
    });
  });
  const timer = setTimeout(() => { if (!used) { stop(); status('Pairing code expired'); } }, 120000);
  function stop() {
    if (stopped) return;
    stopped = true; clearTimeout(timer); secret.fill(0);
    for (const socket of sockets) socket.destroy();
    server.close();
  }
  return { stop };
}
module.exports = { isPrivateIPv4, startPairing };
