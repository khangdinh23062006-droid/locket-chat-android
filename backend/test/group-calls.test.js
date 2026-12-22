const { test } = require('node:test');
const assert = require('node:assert/strict');
const http = require('node:http');
const jwt = require('jsonwebtoken');
const { Server } = require('socket.io');
const { io: client } = require('socket.io-client');
const configure = require('../src/sockets/chat.socket');
const emit = (s, e, b) => new Promise((resolve, reject) => s.timeout(2000).emit(e, b, (error, reply) => error ? reject(error) : resolve(reply)));
const start = s => emit(s, 'groupcall:start', { conversationId: 9 });
const accept = (s, callId) => emit(s, 'groupcall:accept', { callId });
const wait = ms => new Promise(resolve => setTimeout(resolve, ms));
function event(s, name) {
    return new Promise((resolve, reject) => {
        const done = data => { clearTimeout(timer); resolve(data); };
        const timer = setTimeout(() => { s.off(name, done); reject(new Error(name + ' timed out')); }, 2000); s.once(name, done);
    });
}
async function setup(t, options = {}) {
    const server = http.createServer(), io = new Server(server), ids = new Set([1,2,3,4,5,6,7]);
    configure(io, { database: { query: async (sql, [id]) => [id === 9 && sql.includes("'GROUP'") ? [...ids].map(user_id => ({ user_id, full_name: 'User ' + user_id, title: 'Team' })) :
        id === 7 && sql.includes("'DIRECT'") ? [1,2].map(user_id => ({ user_id, full_name: 'User ' + user_id })) : []] }, ...options });
    await new Promise(resolve => server.listen(0, '127.0.0.1', resolve));
    t.after(() => new Promise(resolve => io.close(resolve)));
    const connect = async id => {
        const s = client('http://127.0.0.1:' + server.address().port, { auth: { token: jwt.sign({ id }, process.env.JWT_SECRET || 'locket_chat_super_secret_jwt_key_2026') }, transports: ['websocket'], forceNew: true, reconnection: false });
        t.after(() => s.disconnect()); await event(s, 'connect'); await emit(s, 'call:presence', { available: true }); return s;
    };
    return { connect, ids };
}

test('group calls: three participants exchange isolated pairwise signaling', async t => {
    const { connect } = await setup(t), a=await connect(1), b=await connect(2), c=await connect(3), outsider=await connect(8);
    const incoming=event(b,'groupcall:incoming'), call=await start(a); assert.equal(call.ok,true); assert.equal((await incoming).callerName,'Team');
    assert.equal((await accept(b,call.callId)).participants.length,2);
    assert.equal((await accept(c,call.callId)).participants.length,3);
    let leaks=0; c.on('groupcall:signal',()=>leaks++); outsider.on('groupcall:signal',()=>leaks++);
    const signal=event(b,'groupcall:signal');
    assert.equal((await emit(a,'groupcall:signal',{callId:call.callId,toUserId:2,data:{type:'offer',sdp:'a-b'}})).ok,true);
    assert.equal((await signal).fromUserId,1);
    assert.equal((await emit(b,'groupcall:signal',{callId:call.callId,toUserId:1,data:{type:'answer',sdp:'b-a'}})).ok,true);
    await wait(20); assert.equal(leaks,0);
    assert.equal((await emit(c,'groupcall:signal',{callId:call.callId,toUserId:1,data:{type:'offer',sdp:'wrong-role'}})).code,'INVALID_SIGNAL');
});
test('group calls: outsiders and unselected devices cannot join, signal or terminate', async t => {
    const {connect}=await setup(t),a=await connect(1),b=await connect(2),other=await connect(2),stranger=await connect(8),call=await start(a);
    assert.equal((await start(stranger)).code,'FORBIDDEN'); assert.equal((await accept(stranger,call.callId)).ok,false);
    await accept(b,call.callId);
    for(const s of [stranger,other]) {
        assert.equal((await emit(s,'groupcall:end',{callId:call.callId})).ok,false);
        assert.equal((await emit(s,'groupcall:signal',{callId:call.callId,toUserId:1,data:{type:'offer',sdp:'forged'}})).ok,false);
    }
    assert.equal((await accept(other,call.callId)).ok,false);
});
test('group calls: decline is personal and creator can leave while other members continue', async t => {
    const {connect}=await setup(t),a=await connect(1),b=await connect(2),c=await connect(3),d=await connect(4),call=await start(a);
    assert.equal((await emit(d,'groupcall:end',{callId:call.callId})).ok,true);
    await accept(b,call.callId); await accept(c,call.callId);
    const updated=event(b,'groupcall:peers'); await emit(a,'groupcall:end',{callId:call.callId}); assert.equal((await updated).participants.length,2);
    assert.equal((await emit(b,'groupcall:signal',{callId:call.callId,toUserId:1,data:{type:'candidate',candidate:'late'}})).code,'PEER_LEFT');
    assert.equal((await emit(b,'groupcall:signal',{callId:call.callId,toUserId:3,data:{type:'offer',sdp:'b-c'}})).ok,true);
    const ended=event(c,'groupcall:ended'); await emit(b,'groupcall:end',{callId:call.callId}); assert.equal((await ended).reason,'HANGUP');
});
test('group calls: concurrent starts join one room, enforce capacity and allow late joining', async t => {
    const {connect}=await setup(t),people=[]; for(let i=1;i<=7;i++) people.push(await connect(i));
    const calls=await Promise.all(people.slice(0,3).map(start)); assert.ok(calls.every(c=>c.ok)); assert.equal(new Set(calls.map(c=>c.callId)).size,1);
    for(const p of people.slice(3,6)) assert.equal((await start(p)).ok,true);
    assert.equal((await start(people[6])).code,'FULL');
    await emit(people[2],'groupcall:end',{callId:calls[0].callId}); assert.equal((await start(people[6])).participants.length,6);
});
test('group calls: busy state is shared with direct calls and cleared on disconnect', async t => {
    const {connect}=await setup(t),a=await connect(1),b=await connect(2),call=await start(a); await accept(b,call.callId);
    assert.equal((await emit(a,'call:start',{conversationId:7,mode:'audio'})).code,'BUSY');
    const ended=event(b,'groupcall:ended'); a.disconnect(); await ended;
    const again=await connect(1); assert.equal((await emit(again,'call:start',{conversationId:7,mode:'audio'})).ok,true);
    assert.equal((await start(b)).code,'BUSY');
});
test('group calls: ring expiry and connection timeout clean up invitations and busy state', async t => {
    const {connect}=await setup(t,{ringMs:60,connectMs:80}),a=await connect(1),b=await connect(2);
    let ended=event(a,'groupcall:ended'); await start(a); assert.equal((await ended).reason,'NO_ANSWER');
    const call=await start(a); await accept(b,call.callId); ended=event(a,'groupcall:ended'); assert.equal((await ended).reason,'CONNECTION_TIMEOUT');
    assert.equal((await start(a)).ok,true);
});
test('group calls: membership is checked again at accept and relay, and invalid SDP is rejected', async t => {
    const {connect,ids}=await setup(t),a=await connect(1),b=await connect(2),c=await connect(3),call=await start(a);
    ids.delete(3); assert.equal((await accept(c,call.callId)).code,'FORBIDDEN'); await accept(b,call.callId);
    assert.equal((await emit(a,'groupcall:signal',{callId:call.callId,toUserId:2,data:{type:'offer',sdp:'x'.repeat(65537)}})).code,'INVALID_SIGNAL');
    ids.delete(2); assert.equal((await emit(a,'groupcall:signal',{callId:call.callId,toUserId:2,data:{type:'offer',sdp:'offer'}})).code,'PEER_LEFT');
});
