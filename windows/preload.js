'use strict';
const { contextBridge, ipcRenderer } = require('electron');
contextBridge.exposeInMainWorld('miCam', { interfaces: () => ipcRenderer.invoke('interfaces'), start: host => ipcRenderer.invoke('start', host), stop: () => ipcRenderer.invoke('stop'), onStatus: fn => ipcRenderer.on('status', (_e, value) => fn(value)), onCode: fn => ipcRenderer.on('code', (_e, value) => fn(value)), onMic: fn => ipcRenderer.on('mic', (_e, value) => fn(value)) });
