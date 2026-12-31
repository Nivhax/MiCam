'use strict';
const { ipcMain, desktopCapturer, session } = require('electron');
let peer = null, sending = false, windowRef = null, tokens = 64000, last = 0;
function notify() { if (windowRef && !windowRef.isDestroyed()) windowRef.webContents.send('speaker-closed'); }
function stop(notifyRenderer = true) {
  if (sending && peer && !peer.destroyed) peer.write(JSON.stringify({ type: 'speaker-stop' }) + '\n');
  sending = false;
  if (notifyRenderer) notify();
}
function setPeer(socket) {
  stop(); peer = socket;
  socket.once('close', () => { if (peer === socket) { peer = null; sending = false; notify(); } });
}
function install(win) {
  windowRef = win;
  const trusted = e => e.sender === win.webContents;
  session.defaultSession.setDisplayMediaRequestHandler((request, callback) => {
    const respond = value => { try { Promise.resolve(callback(value)).catch(() => {}); } catch (_) {} };
    const expected = peer;
    if (!expected || request.frame !== win.webContents.mainFrame) return respond({});
    desktopCapturer.getSources({ types: ['screen'], thumbnailSize: { width: 0, height: 0 } }).then(sources => respond(peer === expected && sources[0] ? { video: sources[0], audio: 'loopback' } : {})).catch(() => respond({}));
  });
  ipcMain.handle('speaker-begin', e => {
    if (!trusted(e) || !peer || peer.destroyed || sending) throw new Error('Not connected');
    sending = true; tokens = 64000; last = Date.now();
    peer.write(JSON.stringify({ type: 'speaker-start', rate: 16000, channels: 1, format: 's16le' }) + '\n');
  });
  ipcMain.handle('speaker-end', e => { if (!trusted(e)) throw new Error('Denied'); stop(false); });
  ipcMain.on('speaker-frame', (e, data) => {
    if (!trusted(e) || !sending || !peer || peer.destroyed || !(data instanceof Uint8Array)) return;
    if (data.byteLength < 2 || data.byteLength > 2048 || data.byteLength % 2 || peer.writableLength > 1536) return;
    const now = Date.now(); tokens = Math.min(64000, tokens + Math.max(0, now - last) * 64); last = now;
    if (tokens < data.byteLength) return;
    tokens -= data.byteLength;
    const bytes = Buffer.from(data.buffer, data.byteOffset, data.byteLength);
    peer.write(JSON.stringify({ type: 'speaker-pcm', data: bytes.toString('base64') }) + '\n');
  });
}
function clearPeer() { stop(); peer = null; }
module.exports = { install, setPeer, clearPeer };
