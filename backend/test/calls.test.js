const { test } = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const jwt = require('jsonwebtoken');
const { Server } = require('socket.io');
const { io: client } = require('socket.io-client');
const configure = require('../src/sockets/chat.socket');

function event(socket, name) {
    return new Promise((resolve, reject) => {
        const timer = setTimeout(() => { socket.off(name, done); reject(new Error('Timeout: ' + name)); }, 2500);
        const done = body => { clearTimeout(timer); resolve(body); };
        socket.once(name, done);
    });
}
function emit(socket, name, body) {
    return new Promise((resolve, reject) => socket.timeout(2500).emit(name, body, (error, reply) => error ? reject(error) : resolve(reply)));
}
async function setup(t, options = {}) {
    const server = http.createServer(), io = new Server(server);
    configure(io, { database: { query: async (sql, params) => [params[0] === 7 ?
        [{ user_id: 1, full_name: 'Caller' }, { user_id: 2, full_name: 'Receiver' }] : []] }, ...options });
    await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
    t.after(() => new Promise(resolve => io.close(resolve)));
    const connect = async (id, available = true) => {
        const socket = client('http://127.0.0.1:' + server.address().port, {
            auth: { token: jwt.sign({ id }, process.env.JWT_SECRET || 'locket_chat_super_secret_jwt_key_2026') },
            transports: ['websocket'], forceNew: true, reconnection: false
        });
        t.after(() => socket.disconnect());
        await event(socket, 'connect');
        if (available) await emit(socket, 'call:presence', { available: true });
        return socket;
    };
    return { connect, io };
}
const start = socket => emit(socket, 'call:start', { conversationId: 7, mode: 'video' });

test('calls: authenticated peers exchange SDP and ICE only after accept', { timeout: 6000 }, async t => {
    const { connect } = await setup(t), a = await connect(1), b = await connect(2), stranger = await connect(3);
    let leaked = 0; stranger.on('call:signal', () => leaked++); stranger.on('call:incoming', () => leaked++);
    const ringing = event(b, 'call:incoming'), call = await start(a);
    assert.equal(call.ok, true); assert.ok(call.iceServers.length); assert.equal((await ringing).callerName, 'Caller');
    assert.equal((await emit(a, 'call:signal', { callId: call.callId, data: { type: 'offer', sdp: 'early' } })).code, 'FORBIDDEN');
    assert.equal((await emit(stranger, 'call:accept', { callId: call.callId })).ok, false);
    const accepted = event(a, 'call:accepted'); assert.equal((await emit(b, 'call:accept', { callId: call.callId })).ok, true); await accepted;
    const offer = event(b, 'call:signal');
    assert.equal((await emit(a, 'call:signal', { callId: call.callId, data: { type: 'offer', sdp: 'offer-sdp' } })).ok, true);
    assert.equal((await offer).data.sdp, 'offer-sdp');
    assert.equal((await emit(stranger, 'call:signal', { callId: call.callId, data: { type: 'answer', sdp: 'forged' } })).ok, false);
    assert.equal((await emit(a, 'call:signal', { callId: call.callId, data: { type: 'answer', sdp: 'wrong role' } })).ok, false);
    const answer = event(a, 'call:signal');
    assert.equal((await emit(b, 'call:signal', { callId: call.callId, data: { type: 'answer', sdp: 'answer-sdp' } })).ok, true); await answer;
    const candidate = event(b, 'call:signal');
    assert.equal((await emit(a, 'call:signal', { callId: call.callId, data: { type: 'candidate', candidate: 'candidate:1', sdpMid: '0', sdpMLineIndex: 0 } })).ok, true); await candidate;
    assert.equal((await emit(a, 'call:signal', { callId: call.callId, data: { type: 'offer', sdp: 'duplicate' } })).ok, false);
    const ended = event(b, 'call:ended'); assert.equal((await emit(a, 'call:end', { callId: call.callId })).ok, true);
    assert.equal((await ended).reason, 'HANGUP'); assert.equal(leaked, 0);
});
test('calls: invalid rooms, nonmembers, group rooms and offline receivers are rejected', async t => {
    const { connect } = await setup(t), a = await connect(1), b = await connect(2, false), c = await connect(3);
    assert.equal((await emit(a, 'call:start', { conversationId: 0, mode: 'audio' })).code, 'INVALID_REQUEST');
    assert.equal((await emit(a, 'call:start', { conversationId: 7, mode: 'fake' })).code, 'INVALID_REQUEST');
    assert.equal((await emit(a, 'call:start', { conversationId: 8, mode: 'audio' })).code, 'FORBIDDEN');
    assert.equal((await start(c)).code, 'FORBIDDEN');
    assert.equal((await start(a)).code, 'OFFLINE');
    await emit(b, 'call:presence', { available: true }); assert.equal((await start(a)).ok, true);
});
test('calls: simultaneous starts reserve users once and decline releases both users', async t => {
    const { connect } = await setup(t), a = await connect(1), b = await connect(2);
    const results = await Promise.all([start(a), start(a), start(b)]);
    assert.equal(results.filter(r => r.ok).length, 1);
    assert.ok(results.filter(r => !r.ok).every(r => r.code === 'BUSY'));
    const callId = results.find(r => r.ok).callId, caller = results[0].ok ? a : b, receiver = caller === a ? b : a;
    const ended = event(caller, 'call:ended'); await emit(receiver, 'call:end', { callId }); assert.equal((await ended).reason, 'DECLINED');
    assert.equal((await start(a)).ok, true);
});
test('calls: only the selected device can signal and other devices are dismissed', async t => {
    const { connect } = await setup(t), a = await connect(1), first = await connect(2), second = await connect(2), callerOther = await connect(1);
    const call = await start(a), dismissed = event(second, 'call:ended');
    assert.equal((await emit(callerOther, 'call:end', { callId: call.callId })).ok, false);
    assert.equal((await emit(first, 'call:accept', { callId: call.callId })).ok, true);
    assert.equal((await dismissed).reason, 'ANSWERED_ELSEWHERE');
    assert.equal((await emit(second, 'call:accept', { callId: call.callId })).ok, false);
    assert.equal((await emit(second, 'call:signal', { callId: call.callId, data: { type: 'offer', sdp: 'forged' } })).ok, false);
    assert.equal((await emit(second, 'call:end', { callId: call.callId })).ok, false);
});
test('calls: ring timeout dismisses both screens and late acceptance cannot revive a call', async t => {
    const { connect } = await setup(t, { ringMs: 80 }), a = await connect(1), b = await connect(2);
    const endedA = event(a, 'call:ended'), endedB = event(b, 'call:ended'), call = await start(a);
    assert.equal((await endedA).reason, 'NO_ANSWER'); assert.equal((await endedB).reason, 'NO_ANSWER');
    assert.equal((await emit(b, 'call:accept', { callId: call.callId })).ok, false);
    assert.equal((await start(a)).ok, true);
});
test('calls: canceled, disconnected and failed connection calls release busy state', async t => {
    const { connect } = await setup(t, { connectMs: 80 }), a = await connect(1), b = await connect(2);
    let call = await start(a), ended = event(b, 'call:ended');
    await emit(a, 'call:end', { callId: call.callId }); assert.equal((await ended).reason, 'CANCELLED');
    call = await start(a); ended = event(b, 'call:ended'); a.disconnect(); assert.equal((await ended).reason, 'DISCONNECTED');
    const another = await connect(1); call = await start(another); ended = event(another, 'call:ended');
    await emit(b, 'call:accept', { callId: call.callId }); assert.equal((await ended).reason, 'CONNECTION_TIMEOUT');
    assert.equal((await start(another)).ok, true);
});
test('calls: oversized SDP and malformed ICE are not forwarded', async t => {
    const { connect } = await setup(t), a = await connect(1), b = await connect(2), call = await start(a);
    await emit(b, 'call:accept', { callId: call.callId });
    for (const data of [{ type: 'offer', sdp: 'x'.repeat(65537) }, { type: 'candidate', candidate: 'x', sdpMLineIndex: -1 }, { type: 'unknown' }])
        assert.equal((await emit(a, 'call:signal', { callId: call.callId, data })).code, 'INVALID_SIGNAL');
});

test('calls: both peers must finish negotiation before canceling the connection deadline', async t => {
    const { connect } = await setup(t, { connectMs: 150 }), a = await connect(1), b = await connect(2), call = await start(a);
    await emit(b, 'call:accept', { callId: call.callId });
    assert.equal((await emit(a, 'call:signal', { callId: call.callId, data: { type: 'connected' } })).code, 'INVALID_SIGNAL');
    await emit(a, 'call:signal', { callId: call.callId, data: { type: 'offer', sdp: 'offer' } });
    await emit(b, 'call:signal', { callId: call.callId, data: { type: 'answer', sdp: 'answer' } });
    for (const socket of [a, b]) assert.equal((await emit(socket, 'call:signal', { callId: call.callId, data: { type: 'connected' } })).ok, true);
    await new Promise(resolve => setTimeout(resolve, 200));
    assert.equal((await start(a)).code, 'BUSY');
    assert.equal((await emit(a, 'call:end', { callId: call.callId })).ok, true);
});
