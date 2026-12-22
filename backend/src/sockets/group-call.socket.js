const { randomUUID } = require('node:crypto');

module.exports = (io, { database, busy, ready, iceServers, ringMs, connectMs }) => {
    const rooms = new Map(), byConversation = new Map();
    const send = (id, event, body) => io.to(id).emit('groupcall:' + event, body);
    const members = async id => (await database.query(`SELECT cm.user_id, u.full_name, c.title FROM conversation_members cm
        JOIN conversations c ON c.id=cm.conversation_id JOIN users u ON u.id=cm.user_id
        WHERE cm.conversation_id=? AND c.type='GROUP'`, [id]))[0];
    const roster = room => [...room.people.values()].map(p => ({ userId: p.userId, name: p.name }));
    const broadcast = room => { for (const p of room.people.values()) send(p.socketId, 'peers', { callId: room.id, participants: roster(room) }); };
    function close(room, reason) {
        if (!rooms.delete(room.id)) return;
        byConversation.delete(room.conversationId); clearTimeout(room.timer); clearInterval(room.membershipTimer);
        for (const link of room.links.values()) clearTimeout(link.timer);
        for (const p of room.people.values()) { busy.delete(p.userId); send(p.socketId, 'ended', { callId: room.id, reason }); }
        for (const id of room.invites) send(id, 'ended', { callId: room.id, reason });
    }
    function leave(room, userId, reason = 'HANGUP') {
        const person = room.people.get(userId); if (!person) return;
        room.people.delete(userId); busy.delete(userId); send(person.socketId, 'ended', { callId: room.id, reason });
        for (const [key, link] of room.links) if (link.a === userId || link.b === userId) { clearTimeout(link.timer); room.links.delete(key); }
        if (room.people.size < 2) close(room, reason); else broadcast(room);
    }
    function join(room, socket, member) {
        const existing = [...room.people.values()];
        room.people.set(socket.userId, { userId: socket.userId, socketId: socket.id, name: member.full_name }); busy.set(socket.userId, room.id);
        for (const p of existing) {
            const a = Math.min(p.userId, socket.userId), b = Math.max(p.userId, socket.userId);
            const link = { a, b, count: new Map(), connected: new Set() };
            link.timer = setTimeout(() => { if (rooms.has(room.id)) leave(room, socket.userId, 'CONNECTION_TIMEOUT'); }, connectMs); link.timer.unref();
            room.links.set(a + ':' + b, link);
        }
        for (const id of [...room.invites]) {
            const device = io.sockets.sockets.get(id);
            if (device?.userId === socket.userId) { room.invites.delete(id); if (id !== socket.id) send(id, 'ended', { callId: room.id, reason: 'ANSWERED_ELSEWHERE' }); }
        }
        broadcast(room);
        return { ok: true, callId: room.id, selfId: socket.userId, iceServers, participants: roster(room) };
    }
    io.on('connection', socket => {
        const handle = (event, action) => socket.on('groupcall:' + event, async (body, ack) => {
            try { const result = await action(body || {}); if (typeof ack === 'function') ack(result); }
            catch (error) { console.error('Group call:', error.code || error.name); if (typeof ack === 'function') ack({ ok: false, code: 'INTERNAL_ERROR' }); }
        });
        const enter = (room, socket, member) => {
            if (!socket.connected || !ready.has(socket.id)) return { ok: false, code: 'OFFLINE' };
            if (!rooms.has(room.id)) return { ok: false, code: 'STALE_CALL' };
            if (busy.has(socket.userId)) return { ok: false, code: 'BUSY' };
            if (room.people.size >= 6) return { ok: false, code: 'FULL' };
            return join(room, socket, member);
        };
        handle('start', async body => {
            if (!Number.isSafeInteger(body.conversationId) || body.conversationId <= 0) return { ok: false, code: 'INVALID_REQUEST' };
            const list = await members(body.conversationId), member = list.find(m => m.user_id === socket.userId);
            if (!member) return { ok: false, code: 'FORBIDDEN' };
            if (!ready.has(socket.id) || !socket.connected) return { ok: false, code: 'OFFLINE' };
            if (busy.has(socket.userId)) return { ok: false, code: 'BUSY' };
            const current = rooms.get(byConversation.get(body.conversationId));
            if (current) return enter(current, socket, member);
            const targets = [...io.sockets.sockets.values()].filter(s => s.userId !== socket.userId && ready.has(s.id) && !busy.has(s.userId) && list.some(m => m.user_id === s.userId));
            if (!targets.length) return { ok: false, code: 'OFFLINE' };
            const room = { id: randomUUID(), conversationId: body.conversationId, people: new Map(), invites: new Set(targets.map(s => s.id)), links: new Map() };
            rooms.set(room.id, room); byConversation.set(room.conversationId, room.id);
            room.membershipTimer = setInterval(async () => {
                if (room.checking) return; room.checking = true;
                try {
                    const current = await members(room.conversationId); if (!rooms.has(room.id)) return;
                    for (const p of [...room.people.values()]) if (!current.some(m => m.user_id === p.userId)) leave(room, p.userId, 'FORBIDDEN');
                    for (const id of [...room.invites]) if (!current.some(m => m.user_id === io.sockets.sockets.get(id)?.userId)) { room.invites.delete(id); send(id, 'ended', { callId: room.id, reason: 'FORBIDDEN' }); }
                } catch (error) { if (rooms.has(room.id)) close(room, 'DISCONNECTED'); }
                finally { room.checking = false; }
            }, 10000); room.membershipTimer.unref();
            room.timer = setTimeout(() => {
                for (const id of room.invites) send(id, 'ended', { callId: room.id, reason: 'NO_ANSWER' }); room.invites.clear();
                if (room.people.size < 2) close(room, 'NO_ANSWER');
            }, ringMs); room.timer.unref();
            const result = join(room, socket, member);
            for (const id of room.invites) send(id, 'incoming', { callId: room.id, conversationId: room.conversationId, callerName: member.title || 'Cuộc gọi nhóm', mode: 'audio' });
            return result;
        });
        handle('accept', async body => {
            const room = rooms.get(body.callId); if (!room || !room.invites.has(socket.id)) return { ok: false, code: 'STALE_CALL' };
            const list = await members(room.conversationId), member = list.find(m => m.user_id === socket.userId);
            if (!member) return { ok: false, code: 'FORBIDDEN' };
            return enter(room, socket, member);
        });
        handle('signal', async body => {
            const room = rooms.get(body.callId), source = room?.people.get(socket.userId), target = room?.people.get(body.toUserId);
            if (!source || source.socketId !== socket.id) return { ok: false, code: 'FORBIDDEN' };
            if (!target) return { ok: false, code: 'PEER_LEFT' };
            if (target.userId === socket.userId) return { ok: false, code: 'INVALID_SIGNAL' };
            const list = await members(room.conversationId);
            if (!rooms.has(room.id) || room.people.get(source.userId) !== source) return { ok: false, code: 'STALE_CALL' };
            if (room.people.get(target.userId) !== target) return { ok: false, code: 'PEER_LEFT' };
            for (const p of [source, target]) if (!list.some(m => m.user_id === p.userId)) { leave(room, p.userId, 'FORBIDDEN'); return { ok: false, code: p === source ? 'FORBIDDEN' : 'PEER_LEFT' }; }
            const link = room.links.get(Math.min(source.userId, target.userId) + ':' + Math.max(source.userId, target.userId)), data = body.data;
            if (!link || !data || !['offer', 'answer', 'candidate', 'connected'].includes(data.type)) return { ok: false, code: 'INVALID_SIGNAL' };
            if (data.type === 'connected') {
                if (!link.offer || !link.answer) return { ok: false, code: 'INVALID_SIGNAL' };
                link.connected.add(socket.id); if (link.connected.size === 2) clearTimeout(link.timer);
                return { ok: true };
            }
            if (data.type === 'candidate') {
                const count = (link.count.get(socket.id) || 0) + 1;
                if (count > 256 || typeof data.candidate !== 'string' || data.candidate.length > 8192 || !Number.isInteger(data.sdpMLineIndex) || data.sdpMLineIndex < 0 || data.sdpMLineIndex > 64 || !(data.sdpMid === null || typeof data.sdpMid === 'string' && data.sdpMid.length < 256)) return { ok: false, code: 'INVALID_SIGNAL' };
                link.count.set(socket.id, count);
            } else {
                if (typeof data.sdp !== 'string' || !data.sdp.length || data.sdp.length > 65536 ||
                    data.type === 'offer' && (source.userId !== link.a || link.offer) || data.type === 'answer' && (source.userId !== link.b || !link.offer || link.answer)) return { ok: false, code: 'INVALID_SIGNAL' };
                link[data.type] = true;
            }
            send(target.socketId, 'signal', { callId: room.id, fromUserId: source.userId, data }); return { ok: true };
        });
        handle('end', body => {
            const room = rooms.get(body.callId); if (!room) return { ok: false, code: 'STALE_CALL' };
            if (room.people.get(socket.userId)?.socketId === socket.id) { leave(room, socket.userId); return { ok: true }; }
            if (!room.invites.delete(socket.id)) return { ok: false, code: 'FORBIDDEN' };
            send(socket.id, 'ended', { callId: room.id, reason: 'DECLINED' });
            if (!room.invites.size && room.people.size < 2) close(room, 'NO_ANSWER'); return { ok: true };
        });
        socket.on('disconnect', () => {
            for (const room of rooms.values()) {
                if (room.people.get(socket.userId)?.socketId === socket.id) leave(room, socket.userId, 'DISCONNECTED');
                else if (room.invites.delete(socket.id) && !room.invites.size && room.people.size < 2) close(room, 'NO_ANSWER');
            }
        });
    });
};
