'use strict';
const status = document.querySelector('#status'), code = document.querySelector('#code'), network = document.querySelector('#network');
window.miCam.onStatus(value => { status.textContent = value; });
window.miCam.onCode(value => { code.value = value; });
async function loadInterfaces() {
  const list = await window.miCam.interfaces();
  const selected = network.value;
  network.replaceChildren();
  for (const { name, address } of list) network.add(new Option(name + ' - ' + address, address));
  if (list.some(item => item.address === selected)) network.value = selected;
  document.querySelector('#start').disabled = !list.length;
  document.querySelector('#refresh').title = list.length ? '' : 'No private IPv4 interface found';
}
document.querySelector('#start').addEventListener('click', async () => { try { if (!network.value) throw new Error('Choose a network'); await window.miCam.start(network.value); } catch (e) { status.textContent = 'Could not start pairing: ' + e.message; } });
document.querySelector('#stop').addEventListener('click', async () => { await window.miCam.stop(); });
function refreshNetworks() {
  return loadInterfaces().catch(() => { status.textContent = 'Could not list network interfaces'; });
}
document.querySelector('#refresh').addEventListener('click', refreshNetworks);
window.addEventListener('focus', refreshNetworks);
refreshNetworks();
const micStatus = document.querySelector('#mic-status');
const micLevel = document.querySelector('#mic-level');
const monitor = document.querySelector('#monitor');
let audio = null, listening = false, nextAudio = 0;
const scheduled = new Set();
function clearAudio() {
  for (const source of scheduled) { try { source.stop(); } catch {} }
  scheduled.clear(); nextAudio = 0;
}
monitor.addEventListener('click', async () => {
  if (listening) { listening = false; clearAudio(); monitor.textContent = 'Enable local monitoring'; return; }
  try { audio ||= new AudioContext(); await audio.resume(); listening = true; monitor.textContent = 'Disable local monitoring'; }
  catch { micStatus.textContent = 'Could not enable audio output'; }
});
window.miCam.onMic(({ kind, data }) => {
  if (kind === 'start') { micStatus.textContent = 'Phone microphone active'; return; }
  if (kind === 'stop') { micStatus.textContent = 'Microphone inactive'; micLevel.value = 0; clearAudio(); return; }
  if (kind !== 'pcm') return;
  const bytes = atob(data);
  const buffer = listening && audio?.state === 'running' && nextAudio <= audio.currentTime + 0.12
    ? audio.createBuffer(1, bytes.length / 2, 16000) : null;
  const samples = buffer?.getChannelData(0);
  let peak = 0;
  for (let i = 0; i < bytes.length / 2; i++) {
    const value = (bytes.charCodeAt(2 * i) | (bytes.charCodeAt(2 * i + 1) << 8)) << 16 >> 16;
    const sample = value / 32768;
    if (samples) samples[i] = sample;
    peak = Math.max(peak, Math.abs(sample));
  }
  micLevel.value = Math.max(peak, micLevel.value * 0.9);
  if (!buffer) return;
  const source = audio.createBufferSource(); source.buffer = buffer; source.connect(audio.destination); scheduled.add(source);
  source.onended = () => scheduled.delete(source);
  const start = Math.max(audio.currentTime + 0.03, nextAudio); source.start(start); nextAudio = start + buffer.duration;
});

const cameraStatus = document.querySelector('#camera-status');
const cameraFrame = document.querySelector('#camera-frame');
let cameraRotation = 0;
window.miCam.onCamera(({ kind, data }) => {
  if (kind === 'start') {
    cameraRotation = data;
    cameraStatus.textContent = 'Waiting for camera frames';
  } else if (kind === 'frame') {
    cameraFrame.style.transform = 'rotate(' + cameraRotation + 'deg)';
    cameraFrame.src = 'data:image/jpeg;base64,' + data;
    cameraFrame.parentElement.hidden = false;
    cameraStatus.textContent = 'Camera streaming';
  } else if (kind === 'stop') {
    cameraFrame.removeAttribute('src');
    cameraFrame.parentElement.hidden = true;
    cameraStatus.textContent = 'Camera off';
  }
});

const pairingOptions = document.querySelector('#pairing-options');
const pairingQR = document.querySelector('#pairing-qr');
const pairingPIN = document.querySelector('#pairing-pin');
const pairingVerification = document.querySelector('#pairing-verification');
window.miCam.onPairingOptions(({ qr, pin, verification }) => {
  pairingOptions.hidden = !(qr || pin);
  pairingQR.hidden = !qr;
  if (qr) pairingQR.src = qr;
  else pairingQR.removeAttribute('src');
  document.querySelector('#pin-details').hidden = !pin;
  pairingPIN.textContent = pin || '';
  pairingVerification.textContent = verification || '';
});
