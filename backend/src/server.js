require('dotenv').config({ path: require('node:path').join(__dirname, '../.env') });
const http = require('node:http');
const { Server } = require('socket.io');
const { createApp } = require('./app');
const db = require('./config/db');

const app = createApp();
const server = http.createServer(app);
const io = new Server(server, { cors: { origin: '*', methods: ['GET', 'POST'] } });
app.set('io', io);
require('./sockets/chat.socket')(io);
const port = Number(process.env.PORT || 5000);
server.listen(port, () => {console.log(`Orbit API listening on port ${server.address().port}`);app.locals.dispatcher.start();});
server.on('error', error => {
    console.error('Server failed:', error.code);
    db.end().finally(() => { process.exitCode = 1; });
});
let stopping = false;
function shutdown() {
    if (stopping) return;
    stopping = true;
    const deadline = setTimeout(() => process.exit(1), 10000);
    deadline.unref();
    app.locals.dispatcher.stop().finally(()=>io.close(() => db.end().finally(() => clearTimeout(deadline))));
}
process.on('SIGINT', shutdown);
process.on('SIGTERM', shutdown);
