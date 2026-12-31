'use strict';
const status = document.querySelector('#status'), code = document.querySelector('#code'), network = document.querySelector('#network');
window.miCam.onStatus(value => { status.textContent = value; });
window.miCam.onCode(value => { code.value = value; });
async function loadInterfaces() { const list = await window.miCam.interfaces(); for (const item of list) { const option = document.createElement('option'); option.value = item.address; option.textContent = item.name + ' - ' + item.address; network.appendChild(option); } if (!list.length) status.textContent = 'No private IPv4 interface found'; }
document.querySelector('#start').addEventListener('click', async () => { try { if (!network.value) throw new Error('Choose a network'); await window.miCam.start(network.value); } catch (e) { status.textContent = 'Could not start pairing: ' + e.message; } });
document.querySelector('#stop').addEventListener('click', async () => { await window.miCam.stop(); });
loadInterfaces().catch(() => { status.textContent = 'Could not list network interfaces'; });
