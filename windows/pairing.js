'use strict';
const tls = require('node:tls');
const crypto = require('node:crypto');
const forge = require('node-forge');
const { deviceIdPattern } = require('./settings');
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
function compactCode(host, port, fingerprint, secret) {
  const payload = Buffer.alloc(70);
  payload.set(host.split('.').map(Number));
  payload.writeUInt16BE(port, 4);
  Buffer.from(fingerprint, 'hex').copy(payload, 6);
  secret.copy(payload, 38);
  return 'MiCam2:' + payload.toString('base64url');
}
function startPairing(host, { ready, approve, status, camera = false, enablePin = false, deviceId = null, connected = () => {} }, allowLoopback = false) {
  if (!isPrivateIPv4(host) && !(allowLoopback && host === '127.0.0.1')) throw new Error('Select a private IPv4 interface');
  const id = identity(), secret = crypto.randomBytes(32), expires = Date.now() + 120000;
  const pin = enablePin ? String(crypto.randomInt(1000000)).padStart(6, '0') : null;
  let pinAttempts = 0;
  let pending = false, stopped = false, pairedName = null, active = null;
  let peerId = null, cameraControls = false, cameraRotation = false, cameraPower = false, microphoneControl = false, resumeToken = null, resumeUntil = 0, resumeTimer;
  const sockets = new Set();

  function accept(socket, reconnected) {
    active = socket;
    clearTimeout(timer);
    clearTimeout(resumeTimer);
    socket.setTimeout(0);
    let heartbeat;
    let lastActivity = Date.now();
    const onActivity = resumeToken ? () => { lastActivity = Date.now(); } : null;
    socket.once('close', () => {
      clearInterval(heartbeat);
      active = null;
      if (stopped) return;
      if (!resumeToken) { stop(); status('Disconnected'); return; }
      resumeUntil = Date.now() + 30000;
      resumeTimer = setTimeout(() => { stop(); status('Disconnected'); }, 30000);
      status('Connection lost. Waiting for the phone to reconnect');
    });
    try { connected(socket, onActivity, peerId, cameraControls, cameraRotation, microphoneControl, cameraPower); } catch { socket.destroy(); return; }
    const approval = { type: 'approved', camera, cameraControls, cameraRotation, microphoneControl, cameraPower };
    if (deviceId) approval.deviceId = deviceId;
    if (resumeToken) approval.resumeToken = resumeToken.toString('hex');
    socket.write(JSON.stringify(approval) + '\n');
    if (onActivity) {
      heartbeat = setInterval(() => {
        if (Date.now() - lastActivity >= 12000) socket.destroy();
        else if (socket.writableLength < 1536) socket.write('{"type":"ping"}\n');
      }, 4000);
    }
    status((reconnected ? 'Reconnected to ' : 'Connected to ') + pairedName);
  }

  function isHexToken(value, token) {
    return token !== null && typeof value === 'string' && /^[0-9a-f]{64}$/.test(value) &&
      crypto.timingSafeEqual(Buffer.from(value, 'hex'), token);
  }

  const server = tls.createServer({ key: id.key, cert: id.cert, minVersion: 'TLSv1.2', handshakeTimeout: 10000 }, socket => {
    socket.setNoDelay(true);
    socket.setKeepAlive(true, 10000);
    sockets.add(socket);
    socket.on('error', () => {});
    socket.on('close', () => { sockets.delete(socket); });
    if (pending || active || stopped || Date.now() > (pairedName ? resumeUntil : expires)) {
      socket.destroy();
      return;
    }
    pending = true;
    socket.setTimeout(15000, () => socket.destroy());
    const clearPending = () => { pending = false; };
    socket.once('close', clearPending);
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
      function activate(reconnected) {
        socket.removeListener('close', clearPending);
        clearPending();
        accept(socket, reconnected);
      }
      if (pairedName) {
        if (request.type !== 'resume' || !isHexToken(request.token, resumeToken) || Date.now() > resumeUntil) {
          socket.destroy();
          return;
        }
        activate(true);
        return;
      }
      let authorized = request.type === 'pair' && isHexToken(request.secret, secret);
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
      pairedName = name;
      cameraControls = camera && request.cameraControls === true;
      cameraRotation = cameraControls && request.cameraRotation === true;
      microphoneControl = request.microphoneControl === true;
      cameraPower = cameraControls && request.cameraPower === true;
      if (typeof request.deviceId === 'string' && deviceIdPattern.test(request.deviceId)) peerId = request.deviceId;
      if (request.reconnect === true) resumeToken = crypto.randomBytes(32);
      secret.fill(0);
      activate(false);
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
      host, port: code.port, fingerprint: id.fp, pin, qr: compactCode(host, code.port, id.fp, secret)
    });
  });
  const timer = setTimeout(() => { stop(); status('Pairing code expired'); }, 120000);
  function stop(graceful = false) {
    if (stopped) return;
    stopped = true;
    clearTimeout(timer);
    clearTimeout(resumeTimer);
    secret.fill(0);
    const notify = graceful && resumeToken ? active : null;
    resumeToken?.fill(0);
    for (const socket of sockets) {
      if (socket === notify) {
        socket.end('{"type":"session-end"}\n');
        setTimeout(() => socket.destroy(), 500).unref();
      } else {
        socket.destroy();
      }
    }
    server.close();
  }
  return { stop };
}
module.exports = { isPrivateIPv4, startPairing };
