'use strict';
const MAX_LINE = 2048;
const MAX_PENDING = 65536;
function attachMicrophone(socket, onEvent) {
  let pending = '', active = false, closed = false, timer = null;
  let tokens = 64000, last = Date.now();
  function endMic() {
    clearTimeout(timer); timer = null;
    if (active) { active = false; onEvent('stop'); }
  }
  function fail() { if (closed) return; closed = true; endMic(); socket.destroy(); }
  function watch() {
    clearTimeout(timer);
    timer = setTimeout(fail, 5000);
    timer.unref?.();
  }
  socket.on('close', () => { closed = true; endMic(); });
  socket.on('data', chunk => {
    if (closed) return;
    pending += chunk;
    if (pending.length > MAX_PENDING) { fail(); return; }
    let index;
    while ((index = pending.indexOf('\n')) !== -1) {
      if (index > MAX_LINE) { fail(); return; }
      const line = pending.slice(0, index); pending = pending.slice(index + 1);
      let msg;
      try { msg = JSON.parse(line); } catch { fail(); return; }
      if (!msg || typeof msg !== 'object' || Array.isArray(msg)) { fail(); return; }
      if (msg.type === 'mic-start') {
        if (active || msg.rate !== 16000 || msg.channels !== 1 || msg.format !== 's16le') { fail(); return; }
        active = true; tokens = 64000; last = Date.now(); watch(); onEvent('start');
      } else if (msg.type === 'mic-stop') {
        endMic();
      } else if (msg.type === 'pcm') {
        if (!active || typeof msg.data !== 'string' || msg.data.length > 856 || !/^[A-Za-z0-9+/]*={0,2}$/.test(msg.data)) { fail(); return; }
        const pcm = Buffer.from(msg.data, 'base64');
        if (!pcm.length || pcm.length > 640 || pcm.length % 2 || pcm.toString('base64') !== msg.data) { fail(); return; }
        const now = Date.now(); tokens = Math.min(64000, tokens + Math.max(0, now - last) * 40); last = now;
        if (tokens < pcm.length) { fail(); return; }
        tokens -= pcm.length; watch(); onEvent('pcm', msg.data);
      } else { fail(); return; }
    }
    if (pending.length > MAX_LINE) fail();
  });
}
module.exports = { attachMicrophone };
