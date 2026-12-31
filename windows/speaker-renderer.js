'use strict';
const sendAudio = document.querySelector('#send-audio');
const sendState = document.querySelector('#send-state');
let stream = null, audioContext = null, processor = null, transmitting = false, starting = false, audioEpoch = 0;
async function endAudio(notify = true) {
  audioEpoch++; starting = false;
  const wasSending = transmitting; transmitting = false;
  if (processor) { processor.onaudioprocess = null; processor.disconnect(); processor = null; }
  if (stream) { stream.getTracks().forEach(t => t.stop()); stream = null; }
  if (audioContext) { audioContext.close().catch(() => {}); audioContext = null; }
  sendAudio.textContent = 'Send Windows audio'; sendState.textContent = 'Windows audio stopped';
  if (wasSending && notify) await window.miCam.speakerEnd().catch(() => {});
}
window.miCam.onSpeakerClosed(() => { endAudio(false); });
sendAudio.addEventListener('click', async () => {
  if (transmitting || starting) { await endAudio(); return; }
  starting = true; const id = ++audioEpoch;
  sendAudio.textContent = 'Stop Windows audio'; sendState.textContent = 'Starting...';
  try {
    const capture = await navigator.mediaDevices.getDisplayMedia({ video: true, audio: true });
    if (id !== audioEpoch) { capture.getTracks().forEach(t => t.stop()); return; }
    stream = capture;
    if (!stream.getAudioTracks().length) throw new Error('System audio unavailable');
    stream.getAudioTracks()[0].onended = () => { endAudio(); };
    audioContext = new AudioContext({ sampleRate: 16000 });
    if (audioContext.sampleRate !== 16000) throw new Error('Sample rate unavailable');
    await audioContext.resume();
    if (id !== audioEpoch) return;
    await window.miCam.speakerBegin();
    if (id !== audioEpoch) { await window.miCam.speakerEnd().catch(() => {}); return; }
    transmitting = true; starting = false;
    const source = audioContext.createMediaStreamSource(stream);
    processor = audioContext.createScriptProcessor(1024, 1, 1);
    const mute = audioContext.createGain(); mute.gain.value = 0;
    processor.onaudioprocess = e => {
      if (!transmitting) return;
      const input = e.inputBuffer.getChannelData(0), bytes = new Uint8Array(input.length * 2), view = new DataView(bytes.buffer);
      for (let i = 0; i < input.length; i++) { const x = Math.max(-1, Math.min(1, input[i])); view.setInt16(i * 2, x < 0 ? x * 32768 : x * 32767, true); }
      window.miCam.speakerFrame(bytes);
    };
    source.connect(processor); processor.connect(mute); mute.connect(audioContext.destination);
    sendState.textContent = 'Sending Windows audio to the paired phone';
  } catch (_) { if (id === audioEpoch) { await endAudio(); sendState.textContent = 'Audio unavailable or connection lost'; } }
});
