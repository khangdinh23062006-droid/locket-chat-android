const Turn = require('node-turn');
const crypto = require('crypto');
module.exports = function startLocalTurn() {
 if (process.env.LOCAL_TURN_ENABLED !== 'true') return;
 const ip = process.env.LOCAL_TURN_RELAY_IP;
 if (!ip) throw new Error('LOCAL_TURN_RELAY_IP is required');
 process.env.TURN_USERNAME = process.env.TURN_USERNAME || 'orbit-local';
 process.env.TURN_PASSWORD = process.env.TURN_PASSWORD || crypto.randomBytes(32).toString('hex');
 process.env.TURN_URLS = 'turn:'+ip+':3478?transport=udp';
 process.env.TURN_RELAY_ONLY = 'false';
 const server = new Turn({
  listeningPort:3478,listeningIps:['127.0.0.1',ip],relayIps:[ip],
  minPort:52000,maxPort:52100,authMech:'long-term',
  credentials:{[process.env.TURN_USERNAME]:process.env.TURN_PASSWORD},
  realm:'orbit-local',debugLevel:'ERROR'
 });
 server.start();
 console.log('Local emulator TURN started on UDP 3478');
 return server;
};
