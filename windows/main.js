'use strict';
const { app, BrowserWindow, ipcMain, dialog } = require('electron');
const os = require('node:os');
const path = require('node:path');
const { isPrivateIPv4, startPairing } = require('./pairing');
const { attachMicrophone } = require('./media');
const speaker = require('./speaker-main');
const QRCode = require('qrcode');
const { advertise } = require('./discovery');
let win, session, stopDiscovery, generation = 0;
let pairingDisplay = 0;
function clearPairingDisplay() {
  pairingDisplay++;
  stopDiscovery?.();
  stopDiscovery = null;
  send('code', '');
  send('pairing-options', {});
}
function interfaces() {
  return Object.entries(os.networkInterfaces()).flatMap(([name, entries]) =>
    (entries || []).filter(e => e.family === 'IPv4' && !e.internal && isPrivateIPv4(e.address)).map(e => ({ name, address: e.address })));
}
function send(channel, value) { if (win && !win.isDestroyed()) win.webContents.send(channel, value); }
function stop() { generation++; speaker.clearPeer(); if (session) session.stop(true); session = null; send('mic', { kind: 'stop' }); send('camera', { kind: 'stop' }); send('status', 'Disconnected'); clearPairingDisplay(); }
function trusted(event) { return win && event.sender === win.webContents; }
ipcMain.handle('interfaces', event => { if (!trusted(event)) throw new Error('Denied'); return interfaces(); });
ipcMain.handle('start', (event, host) => {
  if (!trusted(event) || !interfaces().some(i => i.address === host)) throw new Error('Invalid interface');
  stop(); const id = generation; send('status', 'Creating pairing code...');
  session = startPairing(host, {
    camera: true,
    enablePin: true,
    ready: async (code, endpoint) => {
      if (id !== generation) return;
      const display = pairingDisplay;
      send('code', code);
      send('status', 'Waiting for a phone');
      let qr;
      try { qr = await QRCode.toDataURL(code, { width: 320, errorCorrectionLevel: 'M' }); } catch {}
      if (id !== generation || display !== pairingDisplay) return;
      send('pairing-options', { qr });
      stopDiscovery = advertise(endpoint, available => {
        if (id !== generation || display !== pairingDisplay) return;
        send('pairing-options', {
          qr,
          pin: available ? endpoint.pin : null,
          verification: available ? endpoint.fingerprint.slice(0, 16).match(/.{4}/g).join(' ').toUpperCase() : null
        });
      });
    },
    status: value => { if (id === generation) { send('status', value); if (value.startsWith('Connected') || value === 'Pairing code expired') clearPairingDisplay(); } },
    connected: (socket, onPong) => { speaker.setPeer(socket); attachMicrophone(socket, (kind, data) => { if (id === generation) send('mic', { kind, data }); }, (kind, data) => {
      if (id === generation) send('camera', { kind, data });
    }, onPong); },
    approve: async name => { if (id !== generation) return false;
      const result = await dialog.showMessageBox(win, { type: 'question', buttons: ['Deny', 'Approve'], defaultId: 0, cancelId: 0, message: 'Approve new device?', detail: name + ' wants to pair with MiCam. Only approve a device you own or trust.' });
      return id === generation && result.response === 1;
    }
  });
});
ipcMain.handle('stop', event => { if (!trusted(event)) throw new Error('Denied'); stop(); });
app.whenReady().then(() => {
  win = new BrowserWindow({ width: 760, height: 620, webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false } });
  speaker.install(win); win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', event => event.preventDefault());
  win.loadFile(path.join(__dirname, 'index.html'));
  win.on('closed', () => { stop(); win = null; });
});
app.on('window-all-closed', () => app.quit());
