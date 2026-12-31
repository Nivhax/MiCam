'use strict';
const { app, BrowserWindow, ipcMain, dialog } = require('electron');
const os = require('node:os');
const path = require('node:path');
const { isPrivateIPv4, startPairing } = require('./pairing');
const { attachMicrophone } = require('./media');
const speaker = require('./speaker-main');
const QRCode = require('qrcode');
const { advertise } = require('./discovery');
const { openSettings } = require('./settings');
let win, session, stopDiscovery, settings, cameraPeer = null, micPeer = null, remoteRotation = false, remoteCameraPower = false, generation = 0;
let pairingDisplay = 0;
function clearPairingDisplay() {
  pairingDisplay++;
  stopDiscovery?.();
  stopDiscovery = null;
  send('pairing-options', {});
}
function interfaces() {
  return Object.entries(os.networkInterfaces()).flatMap(([name, entries]) =>
    (entries || []).filter(e => e.family === 'IPv4' && !e.internal && isPrivateIPv4(e.address)).map(e => ({ name, address: e.address })));
}
function send(channel, value) { if (win && !win.isDestroyed()) win.webContents.send(channel, value); }
function setCameraPeer(socket, rotation = false, power = false) {
  cameraPeer = socket;
  remoteRotation = rotation;
  remoteCameraPower = power;
  send('camera-controls', { controls: Boolean(socket), rotation, power });
}
function setMicPeer(socket) {
  micPeer = socket;
  send('mic-controls', Boolean(socket));
}
function stop() { generation++; setCameraPeer(null); setMicPeer(null); speaker.clearPeer(); if (session) session.stop(true); session = null; send('mic', { kind: 'stop' }); send('camera', { kind: 'stop' }); send('status', 'Disconnected'); clearPairingDisplay(); }
function trusted(event) { return win && event.sender === win.webContents; }
ipcMain.handle('interfaces', event => { if (!trusted(event)) throw new Error('Denied'); return { list: interfaces(), preferred: settings?.network() || '' }; });
ipcMain.handle('start', (event, host) => {
  if (!trusted(event) || !interfaces().some(i => i.address === host)) throw new Error('Invalid interface');
  const selected = interfaces().find(item => item.address === host);
  try { settings?.saveNetwork(selected.name); } catch {}
  stop(); const id = generation; send('status', 'Creating pairing code...');
  session = startPairing(host, {
    camera: true,
    enablePin: true,
    deviceId: settings?.deviceId,
    ready: async (_code, endpoint) => {
      if (id !== generation) return;
      const display = pairingDisplay;
      send('status', 'Waiting for a phone');
      let qr;
      try { qr = await QRCode.toDataURL(endpoint.qr, { width: 384, errorCorrectionLevel: 'M', margin: 4 }); } catch {}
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
    connected: (socket, onActivity, _peerId, cameraControls, cameraRotation, microphoneControl, cameraPower) => {
      setCameraPeer(cameraControls ? socket : null, cameraRotation, cameraPower);
      setMicPeer(microphoneControl ? socket : null);
      socket.once('close', () => {
        if (id === generation) { setCameraPeer(null); setMicPeer(null); }
      });
      speaker.setPeer(socket); attachMicrophone(socket, (kind, data) => { if (id === generation) send('mic', { kind, data }); }, (kind, data) => {
      if (id === generation) send('camera', { kind, data });
    }, onActivity); },
    approve: async name => { if (id !== generation) return false;
      const result = await dialog.showMessageBox(win, { type: 'question', buttons: ['Deny', 'Approve'], defaultId: 0, cancelId: 0, message: 'Approve new device?', detail: name + ' wants to pair with MiCam. Only approve a device you own or trust.' });
      return id === generation && result.response === 1;
    }
  });
});
ipcMain.handle('stop', event => { if (!trusted(event)) throw new Error('Denied'); stop(); });
ipcMain.handle('mic-command', (event, enabled) => {
  if (!trusted(event) || !micPeer || micPeer.destroyed || typeof enabled !== 'boolean') return false;
  micPeer.write(JSON.stringify({ type: 'mic-control', enabled }) + '\n');
  return true;
});
ipcMain.handle('camera-command', (event, command, value) => {
  if (!trusted(event) || !cameraPeer || cameraPeer.destroyed) return false;
  const valid = command === 'flip' || (command === 'rotate' && remoteRotation) ||
    (command === 'quality' && [0, 480, 720, 1080].includes(value)) ||
    (command === 'power' && remoteCameraPower && typeof value === 'boolean');
  if (!valid) return false;
  cameraPeer.write(JSON.stringify({ type: 'camera-control', command, quality: value, enabled: command === 'power' ? value : undefined }) + '\n');
  return true;
});
if (process.platform === 'win32') app.setAppUserModelId('Nivhax.MiCam');
app.whenReady().then(() => {
  try { settings = openSettings(path.join(app.getPath('userData'), 'local-settings')); } catch {}
  win = new BrowserWindow({ width: 1080, height: 760, minWidth: 480, minHeight: 530, backgroundColor: '#111416', icon: path.join(__dirname, 'assets', 'micam.png'), webPreferences: { preload: path.join(__dirname, 'preload.js'), contextIsolation: true, sandbox: true, nodeIntegration: false } });
  speaker.install(win); win.webContents.setWindowOpenHandler(() => ({ action: 'deny' }));
  win.webContents.on('will-navigate', event => event.preventDefault());
  win.loadFile(path.join(__dirname, 'index.html'));
  win.on('closed', () => { stop(); win = null; });
});
app.on('window-all-closed', () => app.quit());
