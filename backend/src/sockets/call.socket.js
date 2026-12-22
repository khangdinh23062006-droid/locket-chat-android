const { randomUUID } = require('node:crypto');

module.exports = function configureCalls(io, { database = require('../config/db'), ringMs = 30000, connectMs = 45000 } = {}) {
    const calls = new Map(), busy = new Map(), ready = new Set(), pending = new Set();
    let iceServers = [{ urls: ['stun:stun.l.google.com:19302'] }];
    if (process.env.CALL_ICE_SERVERS) {
        iceServers = JSON.parse(process.env.CALL_ICE_SERVERS);
        if (!Array.isArray(iceServers) || iceServers.length > 10 || iceServers.some(s =>
            !s || !(typeof s.urls === 'string' || Array.isArray(s.urls)) ||
            (Array.isArray(s.urls) ? s.urls : [s.urls]).some(u => typeof u !== 'string' || !/^(stun|stuns|turn|turns):/.test(u))))
            throw new Error('Invalid CALL_ICE_SERVERS');
    }
    const send = (socketId, event, body) => io.to(socketId).emit(event, body);
    const end = (call, reason) => {
        if (!calls.delete(call.id)) return;
        clearTimeout(call.timer);
        busy.delete(call.caller); busy.delete(call.callee);
        for (const id of new Set([call.source, call.target, ...call.targets].filter(Boolean))) send(id, 'call:ended', { callId: call.id, reason });
    };
    const arm = (call, ms, reason) => {
        clearTimeout(call.timer);
        call.timer = setTimeout(() => end(call, reason), ms);
        call.timer.unref();
    };
    require('./group-call.socket')(io, { database, busy, ready, iceServers, ringMs, connectMs });
    io.on('connection', socket => {
        socket.on('call:presence', (body, ack) => {
            if (body?.available === true) ready.add(socket.id); else ready.delete(socket.id);
            if (typeof ack === 'function') ack({ ok: true });
        });
        const handle = (event, action) => socket.on(event, async (body, ack) => {
            const reply = typeof ack === 'function' ? ack : () => {};
            try { reply(await action(body || {})); }
            catch (error) { console.error('Call signaling:', error.code || error.name); reply({ ok: false, code: 'INTERNAL_ERROR' }); }
        });
        handle('call:start', async body => {
            if (!Number.isSafeInteger(body.conversationId) || body.conversationId <= 0 || !['audio', 'video'].includes(body.mode))
                return { ok: false, code: 'INVALID_REQUEST' };
            if (!ready.has(socket.id) || busy.has(socket.userId) || pending.has(socket.userId)) return { ok: false, code: 'BUSY' };
            pending.add(socket.userId);
            try {
                const [members] = await database.query(`SELECT cm.user_id, u.full_name FROM conversation_members cm
                    JOIN conversations c ON c.id=cm.conversation_id JOIN users u ON u.id=cm.user_id
                    WHERE cm.conversation_id=? AND c.type='DIRECT'`, [body.conversationId]);
                if (members.length !== 2 || !members.some(m => m.user_id === socket.userId)) return { ok: false, code: 'FORBIDDEN' };
                const peer = members.find(m => m.user_id !== socket.userId);
                if (!peer || busy.has(peer.user_id) || busy.has(socket.userId)) return { ok: false, code: 'BUSY' };
                const targets = [...io.sockets.sockets.values()].filter(s => s.userId === peer.user_id && ready.has(s.id));
                if (!targets.length) return { ok: false, code: 'OFFLINE' };
                if (!socket.connected || !ready.has(socket.id)) return { ok: false, code: 'OFFLINE' };
                const call = { id: randomUUID(), caller: socket.userId, callee: peer.user_id, source: socket.id,
                    targets: targets.map(s => s.id), mode: body.mode, conversationId: body.conversationId, state: 'ringing', candidates: new Map(), connected: new Set() };
                calls.set(call.id, call); busy.set(call.caller, call.id); busy.set(call.callee, call.id);
                arm(call, ringMs, 'NO_ANSWER');
                for (const id of call.targets) send(id, 'call:incoming', { callId: call.id, mode: call.mode,
                    conversationId: call.conversationId, callerName: members.find(m => m.user_id === call.caller).full_name });
                return { ok: true, callId: call.id, iceServers };
            } finally { pending.delete(socket.userId); }
        });
        const get = body => {
            const call = calls.get(body.callId);
            return call && (call.source === socket.id || call.target === socket.id ||
                (call.state === 'ringing' && call.targets.includes(socket.id))) ? call : null;
        };
        handle('call:accept', body => {
            const call = get(body);
            if (!call || call.state !== 'ringing' || call.callee !== socket.userId || !ready.has(socket.id)) return { ok: false, code: 'STALE_CALL' };
            call.target = socket.id; call.state = 'connecting'; arm(call, connectMs, 'CONNECTION_TIMEOUT');
            for (const id of call.targets) if (id !== socket.id) send(id, 'call:ended', { callId: call.id, reason: 'ANSWERED_ELSEWHERE' });
            send(call.source, 'call:accepted', { callId: call.id });
            return { ok: true, iceServers };
        });
        handle('call:signal', body => {
            const call = get(body);
            if (!call || call.state === 'ringing' || ![call.source, call.target].includes(socket.id)) return { ok: false, code: 'FORBIDDEN' };
            const data = body.data;
            if (!data || !['offer', 'answer', 'candidate', 'connected'].includes(data.type)) return { ok: false, code: 'INVALID_SIGNAL' };
            if (data.type === 'connected') {
                if (!call.offer || !call.answer) return { ok: false, code: 'INVALID_SIGNAL' };
                call.connected.add(socket.id);
                if (call.connected.size === 2) { clearTimeout(call.timer); call.state = 'active'; }
                return { ok: true };
            }
            if (data.type === 'candidate') {
                const count = (call.candidates.get(socket.id) || 0) + 1;
                if (count > 256 || typeof data.candidate !== 'string' || data.candidate.length > 8192 ||
                    !Number.isInteger(data.sdpMLineIndex) || data.sdpMLineIndex < 0 || data.sdpMLineIndex > 64 ||
                    !(data.sdpMid === null || typeof data.sdpMid === 'string' && data.sdpMid.length < 256)) return { ok: false, code: 'INVALID_SIGNAL' };
                call.candidates.set(socket.id, count);
            } else {
                if (typeof data.sdp !== 'string' || data.sdp.length < 1 || data.sdp.length > 65536 ||
                    (data.type === 'offer' && (socket.id !== call.source || call.offer)) ||
                    (data.type === 'answer' && (socket.id !== call.target || !call.offer || call.answer))) return { ok: false, code: 'INVALID_SIGNAL' };
                call[data.type] = true;
            }
            send(socket.id === call.source ? call.target : call.source, 'call:signal', { callId: call.id, data });
            return { ok: true };
        });
        handle('call:end', body => {
            const call = get(body);
            if (!call) return { ok: false, code: 'STALE_CALL' };
            const reason = call.state === 'ringing' ? (socket.userId === call.caller ? 'CANCELLED' : 'DECLINED') : 'HANGUP';
            end(call, reason);
            return { ok: true };
        });
        socket.on('disconnect', () => {
            ready.delete(socket.id);
            const call = calls.get(busy.get(socket.userId));
            if (!call) return;
            if (call.source === socket.id || call.target === socket.id) end(call, 'DISCONNECTED');
            else if (call.state === 'ringing' && call.targets.includes(socket.id) && !call.targets.some(id => ready.has(id))) end(call, 'DISCONNECTED');
        });
    });
    io.engine.on('close', () => { for (const call of calls.values()) clearTimeout(call.timer); calls.clear(); });
};
