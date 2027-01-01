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
sendAudio.addEventListener('click', async () => {
  if (attempt) { await endAudio(); return; }
  const capture = { ending: false };
  attempt = capture;
  const current = () => attempt === capture && !capture.ending;
  sendAudio.textContent = 'Stop Windows audio';
  sendState.textContent = 'Starting...';
  try {
    const stream = await navigator.mediaDevices.getDisplayMedia({
      video: true,
      audio: true
    });
    if (!current()) { stream.getTracks().forEach(track => track.stop()); return; }
    capture.stream = stream;
    const [audioTrack] = stream.getAudioTracks();
    if (!audioTrack) throw new Error('System audio unavailable');
    const [videoTrack] = stream.getVideoTracks();
    videoTrack?.applyConstraints({ frameRate: { max: 5 }, width: { max: 320 }, height: { max: 180 } }).catch(() => {});
    audioTrack.onended = () => { if (current()) endAudio(); };
    const context = new AudioContext({ latencyHint: 'interactive' });
    capture.context = context;
    await context.resume();
    if (!current()) return;
    capture.begin = window.miCam.speakerBegin();
    await capture.begin;
    if (!current()) return;
    const source = context.createMediaStreamSource(stream);
    const processor = context.createScriptProcessor(512, 1, 1);
    capture.processor = processor;
    const mute = context.createGain();
    mute.gain.value = 0;
    let phase = 0, sum = 0, count = 0;
    processor.onaudioprocess = event => {
      if (!current()) return;
      const input = event.inputBuffer.getChannelData(0);
      const bytes = new Uint8Array(Math.ceil(input.length * 16000 / context.sampleRate) * 2);
      const samples = new DataView(bytes.buffer);
      let length = 0;
      for (const sample of input) {
        sum += sample;
        count++;
        phase += 16000;
        while (phase >= context.sampleRate) {
          phase -= context.sampleRate;
          const value = Math.max(-1, Math.min(1, count ? sum / count : sample));
          samples.setInt16(length, value < 0 ? value * 32768 : value * 32767, true);
          length += 2;
          sum = 0;
          count = 0;
        }
      }
      if (length) window.miCam.speakerFrame(bytes.subarray(0, length));
    };
    source.connect(processor);
    processor.connect(mute);
    mute.connect(context.destination);
    sendState.textContent = 'Sending Windows audio to the paired phone';
  } catch (error) {
    if (current()) {
      await endAudio();
      sendState.textContent = 'Windows audio could not start. ' + (error.message || error.name);
    }
  }
});
