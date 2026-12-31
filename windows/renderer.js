'use strict';
const status = document.querySelector('#status'), code = document.querySelector('#code'), network = document.querySelector('#network');
function setConnectionStatus(value) {
  status.textContent = value;
  if (/^(Connected|Reconnected)/.test(value)) status.dataset.state = 'ready';
  else if (/^(Creating|Waiting|Connection lost)/.test(value)) status.dataset.state = 'waiting';
  else if (/(error|Could not|expired)/i.test(value)) status.dataset.state = 'error';
  else status.dataset.state = 'idle';
}
window.miCam.onStatus(setConnectionStatus);
window.miCam.onCode(value => { code.value = value; });
async function loadInterfaces() {
  const { list, preferred } = await window.miCam.interfaces();
  const selected = network.value;
  network.replaceChildren();
  for (const { name, address } of list) network.add(new Option(name + ' - ' + address, address));
  if (list.some(item => item.address === selected)) network.value = selected;
  else {
    const savedNetwork = list.find(item => item.name === preferred);
    if (savedNetwork) network.value = savedNetwork.address;
  }
  document.querySelector('#start').disabled = !list.length;
  document.querySelector('#refresh').title = list.length ? '' : 'No private IPv4 interface found';
}
document.querySelector('#start').addEventListener('click', async () => { try { if (!network.value) throw new Error('Choose a network'); await window.miCam.start(network.value); } catch (e) { setConnectionStatus('Could not start pairing: ' + e.message); } });
document.querySelector('#stop').addEventListener('click', async () => { await window.miCam.stop(); });
function refreshNetworks() {
  return loadInterfaces().catch(() => { setConnectionStatus('Could not list network interfaces'); });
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
const restoreSettings = document.querySelector('#restore-settings');
let savedSettings, settingsGeneration = 0;
window.miCam.onDeviceSettings(({ connected, preset }) => {
  settingsGeneration++;
  listening = false;
  clearAudio();
  monitor.textContent = 'Enable local monitoring';
  savedSettings = connected ? preset : null;
  restoreSettings.hidden = !savedSettings;
});
function saveAudioChoice(key, value) {
  const generation = settingsGeneration;
  window.miCam.saveChoice(key, value).then(preset => {
    if (settingsGeneration !== generation || !preset) return;
    savedSettings = preset;
    restoreSettings.hidden = false;
  }).catch(() => {});
}
restoreSettings.addEventListener('click', () => {
  if (!savedSettings) return;
  if (savedSettings.monitor !== undefined && savedSettings.monitor !== listening) monitor.click();
  if (savedSettings.speaker !== undefined) {
    document.querySelector('#send-audio').dispatchEvent(new CustomEvent('restore-speaker', { detail: savedSettings.speaker }));
  }
});
monitor.addEventListener('click', async () => {
  const generation = settingsGeneration;
  if (listening) { listening = false; clearAudio(); monitor.textContent = 'Enable local monitoring'; saveAudioChoice('monitor', false); return; }
  try { audio ||= new AudioContext(); await audio.resume(); if (generation !== settingsGeneration) return; listening = true; monitor.textContent = 'Disable local monitoring'; saveAudioChoice('monitor', true); }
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
const cameraPlaceholder = document.querySelector('#camera-placeholder');
let cameraRotation = 0;
window.miCam.onCamera(({ kind, data }) => {
  if (kind === 'start') {
    cameraRotation = data;
    cameraStatus.textContent = 'Waiting for camera frames';
  } else if (kind === 'frame') {
    cameraFrame.style.transform = 'rotate(' + cameraRotation + 'deg)';
    cameraFrame.classList.toggle('quarter-turn', cameraRotation % 180 !== 0);
    cameraFrame.src = 'data:image/jpeg;base64,' + data;
    cameraPlaceholder.hidden = true;
    cameraFrame.parentElement.hidden = false;
    cameraStatus.textContent = 'Camera streaming';
  } else if (kind === 'stop') {
    cameraFrame.removeAttribute('src');
    cameraFrame.parentElement.hidden = true;
    cameraPlaceholder.hidden = false;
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
  document.querySelector('#qr-caption').hidden = !qr;
  if (qr) pairingQR.src = qr;
  else pairingQR.removeAttribute('src');
  document.querySelector('#pin-details').hidden = !pin;
  pairingPIN.textContent = pin || '';
  pairingVerification.textContent = verification || '';
});
