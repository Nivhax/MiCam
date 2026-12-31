'use strict';
const dgram = require('node:dgram');
const { isPrivateIPv4 } = require('./pairing');

const PORT = 45871;

function advertise({ host, port, fingerprint }, available) {
  const socket = dgram.createSocket('udp4');
  socket.on('error', () => { available(false); stop(); });
  socket.on('message', (message, remote) => {
    if (!isPrivateIPv4(remote.address) || message.length !== 41 ||
        !/^MiCamPIN:[0-9a-f]{32}$/.test(message.toString('ascii'))) return;
    const response = JSON.stringify({ nonce: message.toString('ascii').slice(9), host, port, fingerprint });
    socket.send(response, remote.port, remote.address, () => {});
  });
  socket.bind(PORT, () => available(true));
  function stop() {
    try { socket.close(); } catch (error) {
      if (error.code !== 'ERR_SOCKET_DGRAM_NOT_RUNNING') throw error;
    }
  }
  return stop;
}

module.exports = { advertise };
