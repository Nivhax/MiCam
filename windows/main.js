'use strict';
const { app, BrowserWindow, ipcMain, dialog } = require('electron');
const os = require('node:os');
const path = require('node:path');
const { isPrivateIPv4, startPairing } = require('./pairing');
const { attachMicrophone } = require('./media');
const speaker = require('./speaker-main');
let win, session, generation = 0;
function interfaces() {
  return Object.entries(os.networkInterfaces()).flatMap(([name, entries]) =>
    (entries || []).filter(e => e.family === 'IPv4' && !e.internal && isPrivateIPv4(e.address)).map(e => ({ name, address: e.address })));
}
function send(channel, value) { if (win && !win.isDestroyed()) win.webContents.send(channel, value); }
function stop() { generation++; speaker.clearPeer(); if (session) session.stop(); session = null; send('mic', { kind: 'stop' }); send('camera', { kind: 'stop' }); send('status', 'Disconnected'); send('code', ''); }
function trusted(event) { return win && event.sender === win.webContents; }
ipcMain.handle('interfaces', event => { if (!trusted(event)) throw new Error('Denied'); return interfaces(); });
ipcMain.handle('start', (event, host) => {
  if (!trusted(event) || !interfaces().some(i => i.address === host)) throw new Error('Invalid interface');
  stop(); const id = generation; send('status', 'Creating pairing code...');
  session = startPairing(host, {
    camera: true,
    ready: code => { if (id === generation) { send('code', code); send('status', 'Waiting for a phone'); } },
    status: value => { if (id === generation) { send('status', value); if (value.startsWith('Connected')) send('code', ''); } },
    connected: socket => { speaker.setPeer(socket); attachMicrophone(socket, (kind, data) => { if (id === generation) send('mic', { kind, data }); }, (kind, data) => {
      if (id === generation) send('camera', { kind, data });
    }); },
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
