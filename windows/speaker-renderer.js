'use strict';
const sendAudio = document.querySelector('#send-audio');
const sendState = document.querySelector('#send-state');
let attempt = null;

async function endAudio(notify = true) {
  const previous = attempt;
  if (!previous || previous.ending) return;
  previous.ending = true;
  sendAudio.disabled = true;
  if (previous.processor) {
    previous.processor.onaudioprocess = null;
    previous.processor.disconnect();
  }
  previous.stream?.getTracks().forEach(track => track.stop());
  const closing = previous.context?.close().catch(() => {});
  if (notify && previous.begin) {
    await previous.begin.then(() => window.miCam.speakerEnd()).catch(() => {});
  }
  await closing;
  attempt = null;
  sendAudio.disabled = false;
  sendAudio.textContent = 'Send Windows audio';
  sendState.textContent = 'Windows audio stopped';
}

window.miCam.onSpeakerClosed(() => { endAudio(false); });
sendAudio.addEventListener('restore-speaker', ({ detail }) => {
  if (Boolean(attempt) !== detail) sendAudio.click();
});
sendAudio.addEventListener('click', async () => {
  if (attempt) { saveAudioChoice('speaker', false); await endAudio(); return; }
  const capture = { ending: false };
  attempt = capture;
  const current = () => attempt === capture && !capture.ending;
  sendAudio.textContent = 'Stop Windows audio';
  sendState.textContent = 'Starting...';
  try {
    const stream = await navigator.mediaDevices.getDisplayMedia({
      video: { frameRate: { max: 5 }, width: { max: 320 }, height: { max: 180 } },
      audio: true
    });
    if (!current()) { stream.getTracks().forEach(track => track.stop()); return; }
    capture.stream = stream;
    const [audioTrack] = stream.getAudioTracks();
    if (!audioTrack) throw new Error('System audio unavailable');
    audioTrack.onended = () => { if (current()) endAudio(); };
    const context = new AudioContext({ sampleRate: 16000, latencyHint: 'interactive' });
    capture.context = context;
    if (context.sampleRate !== 16000) throw new Error('Sample rate unavailable');
    await context.resume();
    if (!current()) return;
    capture.begin = window.miCam.speakerBegin();
    await capture.begin;
    if (!current()) return;
    const source = context.createMediaStreamSource(stream);
    const processor = context.createScriptProcessor(256, 1, 1);
    capture.processor = processor;
    const mute = context.createGain();
    mute.gain.value = 0;
    processor.onaudioprocess = event => {
      if (!current()) return;
      const input = event.inputBuffer.getChannelData(0);
      const bytes = new Uint8Array(input.length * 2);
      const samples = new DataView(bytes.buffer);
      for (let i = 0; i < input.length; i++) {
        const value = Math.max(-1, Math.min(1, input[i]));
        samples.setInt16(i * 2, value < 0 ? value * 32768 : value * 32767, true);
      }
      window.miCam.speakerFrame(bytes);
    };
    source.connect(processor);
    processor.connect(mute);
    mute.connect(context.destination);
    sendState.textContent = 'Sending Windows audio to the paired phone';
    saveAudioChoice('speaker', true);
  } catch (_) {
    if (current()) {
      await endAudio();
      sendState.textContent = 'Audio unavailable or connection lost';
    }
  }
});
