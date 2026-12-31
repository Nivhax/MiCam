'use strict';
const status = document.querySelector('#status'), code = document.querySelector('#code'), network = document.querySelector('#network');
window.miCam.onStatus(value => { status.textContent = value; });
window.miCam.onCode(value => { code.value = value; });
async function loadInterfaces() { const list = await window.miCam.interfaces(); for (const item of list) { const option = document.createElement('option'); option.value = item.address; option.textContent = item.name + ' - ' + item.address; network.appendChild(option); } if (!list.length) status.textContent = 'No private IPv4 interface found'; }
document.querySelector('#start').addEventListener('click', async () => { try { if (!network.value) throw new Error('Choose a network'); await window.miCam.start(network.value); } catch (e) { status.textContent = 'Could not start pairing: ' + e.message; } });
document.querySelector('#stop').addEventListener('click', async () => { await window.miCam.stop(); });
loadInterfaces().catch(() => { status.textContent = 'Could not list network interfaces'; });
const micStatus = document.querySelector('#mic-status');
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
  if (kind === 'stop') { micStatus.textContent = 'Microphone inactive'; clearAudio(); return; }
  if (kind !== 'pcm' || !listening || !audio || audio.state !== 'running') return;
  if (nextAudio > audio.currentTime + 0.25) return;
  const bytes = atob(data), buffer = audio.createBuffer(1, bytes.length / 2, 16000);
  const samples = buffer.getChannelData(0);
  for (let i = 0; i < samples.length; i++) { let v = bytes.charCodeAt(2 * i) | (bytes.charCodeAt(2 * i + 1) << 8); if (v >= 32768) v -= 65536; samples[i] = v / 32768; }
  const source = audio.createBufferSource(); source.buffer = buffer; source.connect(audio.destination); scheduled.add(source);
  source.onended = () => scheduled.delete(source);
  const start = Math.max(audio.currentTime + 0.03, nextAudio); source.start(start); nextAudio = start + buffer.duration;
});
