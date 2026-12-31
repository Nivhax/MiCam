'use strict';
const status = document.querySelector('#status'), network = document.querySelector('#network');
function setConnectionStatus(value) {
  status.textContent = value;
  if (/^(Connected|Reconnected)/.test(value)) status.dataset.state = 'ready';
  else if (/^(Creating|Waiting|Connection lost)/.test(value)) status.dataset.state = 'waiting';
  else if (/(error|Could not|expired)/i.test(value)) status.dataset.state = 'error';
  else status.dataset.state = 'idle';
}
window.miCam.onStatus(setConnectionStatus);
let startupPairing = true;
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
  if (startupPairing && network.value) {
    startupPairing = false;
    document.querySelector('#start').click();
  }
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
const phoneMic = document.querySelector('#phone-mic');
let phoneMicAvailable = false, phoneMicActive = false, micPending = null, micTimer;
function updatePhoneMic() {
  phoneMic.disabled = !phoneMicAvailable || micPending !== null;
  phoneMic.textContent = phoneMicActive ? 'Turn mic off' : 'Turn mic on';
}
function completeMicRequest() {
  clearTimeout(micTimer);
  micPending = null;
  updatePhoneMic();
}
window.miCam.onMicControls(available => {
  phoneMicAvailable = available;
  phoneMicActive = false;
  completeMicRequest();
});
phoneMic.addEventListener('click', async () => {
  const request = { enabled: !phoneMicActive };
  micPending = request;
  updatePhoneMic();
  micStatus.textContent = request.enabled ? 'Starting mic. Check the phone for permission.' : 'Stopping phone mic';
  try {
    if (!await window.miCam.micCommand(request.enabled)) throw new Error('Unavailable');
    if (micPending !== request) return;
    micTimer = setTimeout(() => {
      if (micPending !== request) return;
      completeMicRequest();
      micStatus.textContent = 'No response. Check MiCam on your phone.';
    }, 10000);
  } catch {
    if (micPending !== request) return;
    completeMicRequest();
    micStatus.textContent = 'Phone mic control unavailable';
  }
});

let audio = null, listening = false, nextAudio = 0;
const scheduled = new Set();
function clearAudio() {
  for (const source of scheduled) { try { source.stop(); } catch {} }
  scheduled.clear(); nextAudio = 0;
}
let monitorGeneration = 0;
window.miCam.onCameraControls(() => {
  monitorGeneration++;
  listening = false;
  clearAudio();
  monitor.textContent = 'Monitor';
  monitor.setAttribute('aria-pressed', 'false');
});
monitor.addEventListener('click', async () => {
  const generation = monitorGeneration;
  if (listening) { listening = false; clearAudio(); monitor.textContent = 'Monitor'; monitor.setAttribute('aria-pressed', 'false'); return; }
  try { audio ||= new AudioContext(); await audio.resume(); if (generation !== monitorGeneration) return; listening = true; monitor.textContent = 'Stop monitoring'; monitor.setAttribute('aria-pressed', 'true'); }
  catch { micStatus.textContent = 'Could not enable audio output'; }
});
window.miCam.onMic(({ kind, data }) => {
  if (kind === 'start' || kind === 'stop') {
    phoneMicActive = kind === 'start';
    completeMicRequest();
    micStatus.textContent = phoneMicActive ? 'Phone microphone active' : 'Microphone inactive';
    if (!phoneMicActive) { micLevel.value = 0; clearAudio(); }
    return;
  }
  if (kind === 'error') {
    completeMicRequest();
    micStatus.textContent = {
      foreground: 'Open MiCam on the phone to turn on its mic.',
      permission: 'Microphone permission was denied on the phone.',
      capture: 'The phone microphone could not start or stopped unexpectedly.'
    }[data];
    return;
  }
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
const cameraPowerButton = document.querySelector('#camera-power');
let remoteCameraPower = false, cameraPowerPending = null, cameraPowerTimer;
const cameraQuality = document.querySelector('#camera-quality');
const cameraRotate = document.querySelector('#camera-rotate');
const cameraFlip = document.querySelector('#camera-flip');
let cameraRotation = 0, localRotation = 0, cameraStarted = false, remoteCameraControls = false, remoteRotation = false;
let cameraDescription = 'Camera streaming';
let frameGeneration = 0, pendingFrame = null, decodingFrame = false;
const bitmapRenderer = cameraFrame.getContext('bitmaprenderer');
const canvasPainter = bitmapRenderer ? null : cameraFrame.getContext('2d');
async function paintCameraFrames() {
  if (decodingFrame) return;
  decodingFrame = true;
  try {
    while (pendingFrame) {
      const { data, generation } = pendingFrame;
      pendingFrame = null;
      let bitmap;
      try {
        const bytes = Uint8Array.fromBase64
          ? Uint8Array.fromBase64(data)
          : Uint8Array.from(atob(data), character => character.charCodeAt(0));
        bitmap = await createImageBitmap(new Blob([bytes], { type: 'image/jpeg' }));
        if (!cameraStarted || generation !== frameGeneration) continue;
        if (cameraFrame.width !== bitmap.width || cameraFrame.height !== bitmap.height) {
          cameraFrame.width = bitmap.width;
          cameraFrame.height = bitmap.height;
        }
        if (bitmapRenderer) bitmapRenderer.transferFromImageBitmap(bitmap);
        else canvasPainter.drawImage(bitmap, 0, 0);
        cameraPlaceholder.hidden = true;
        cameraFrame.parentElement.hidden = false;
        if (cameraStatus.textContent !== cameraDescription) cameraStatus.textContent = cameraDescription;
      } catch {} finally { bitmap?.close(); }
    }
  } finally { decodingFrame = false; }
}
function updateCameraTransform() {
  const rotation = (cameraRotation + localRotation) % 360;
  cameraFrame.style.transform = 'rotate(' + rotation + 'deg)';
  cameraFrame.classList.toggle('quarter-turn', rotation % 180 !== 0);
}
function updateCameraControls() {
  cameraQuality.disabled = !remoteCameraControls;
  cameraFlip.disabled = !remoteCameraControls || !cameraStarted;
  cameraRotate.disabled = !cameraStarted;
  cameraPowerButton.disabled = !remoteCameraPower || cameraPowerPending !== null;
  cameraPowerButton.textContent = cameraStarted ? 'Turn camera off' : 'Turn camera on';
}
function completeCameraPower() {
  clearTimeout(cameraPowerTimer);
  cameraPowerPending = null;
  updateCameraControls();
}
window.miCam.onCameraControls(({ controls, rotation, power }) => {
  remoteCameraControls = controls;
  remoteRotation = rotation;
  remoteCameraPower = power;
  completeCameraPower();
  if (!controls) {
    cameraQuality.value = '0';
    localRotation = 0;
  }
  updateCameraControls();
});
async function cameraCommand(command, quality) {
  try {
    if (await window.miCam.cameraCommand(command, quality)) return;
  } catch {}
  cameraStatus.textContent = 'Camera control unavailable';
}
cameraPowerButton.addEventListener('click', async () => {
  const request = { enabled: !cameraStarted };
  cameraPowerPending = request;
  updateCameraControls();
  cameraStatus.textContent = request.enabled ? 'Starting camera. Check the phone for permission.' : 'Stopping phone camera';
  try {
    if (!await window.miCam.cameraCommand('power', request.enabled)) throw new Error('Unavailable');
    if (cameraPowerPending !== request) return;
    cameraPowerTimer = setTimeout(() => {
      if (cameraPowerPending !== request) return;
      completeCameraPower();
      cameraStatus.textContent = 'No response. Check MiCam on your phone.';
    }, 10000);
  } catch {
    if (cameraPowerPending !== request) return;
    completeCameraPower();
    cameraStatus.textContent = 'Phone camera control unavailable';
  }
});
cameraQuality.addEventListener('change', () => cameraCommand('quality', Number(cameraQuality.value)));
cameraFlip.addEventListener('click', () => cameraCommand('flip'));
cameraRotate.addEventListener('click', () => {
  if (remoteRotation) { cameraCommand('rotate'); return; }
  localRotation = (localRotation + 90) % 360;
  updateCameraTransform();
});
window.miCam.onCamera(({ kind, data }) => {
  if (kind === 'start') {
    frameGeneration++;
    pendingFrame = null;
    cameraStarted = true;
    completeCameraPower();
    cameraRotation = typeof data === 'number' ? data : data.rotation;
    if (typeof data === 'object') {
      cameraDescription = (data.front ? 'Front' : 'Rear') + ' · ' + data.width + ' × ' + data.height;
      if ([0, 480, 720, 1080].includes(data.quality)) cameraQuality.value = String(data.quality);
    } else {
      cameraDescription = 'Camera streaming';
    }
    updateCameraControls();
    updateCameraTransform();
    cameraStatus.textContent = 'Waiting for camera frames';
  } else if (kind === 'rotation') {
    cameraRotation = data;
    updateCameraTransform();
  } else if (kind === 'frame') {
    pendingFrame = { data, generation: frameGeneration };
    paintCameraFrames();
  } else if (kind === 'error') {
    completeCameraPower();
    cameraStatus.textContent = {
      foreground: 'Open MiCam on the phone to turn on its camera.',
      permission: 'Camera permission was denied on the phone.',
      capture: 'The phone camera could not start or stopped unexpectedly.'
    }[data];
  } else if (kind === 'stop') {
    frameGeneration++;
    pendingFrame = null;
    cameraStarted = false;
    completeCameraPower();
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
