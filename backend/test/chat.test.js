const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');
const { notify } = require('../src/chat-notifications');

function fixture(options = {}) {
    const calls = [], events = [], pushes = [];
    const message = { id: 9, conversation_id: 7, sender_id: 1, content: 'hello', message_type: 'TEXT' };
    const connection = {
        async beginTransaction() { calls.push('begin'); },
        async commit() { calls.push('commit'); },
        async rollback() { calls.push('rollback'); },
        release() { calls.push('release'); },
        async query(sql, args) {
            calls.push({ sql, args });
            if(options.listFixture && sql.includes('FROM conversations c')) return [[{id:7,type:'DIRECT',target_user_id:2,last_message:'Chào',display_name:'B'}]];
            if(options.listFixture && sql.includes('FROM friendships f JOIN users')) return [[{id:2,full_name:'B'},{id:3,full_name:'C',phone_number:'0987654321'}]];
            if(sql.startsWith('SELECT id FROM conversations WHERE')) return [[{id:7}]];
            if (sql.includes('GET_LOCK')) return [[{ acquired: options.busy ? 0 : 1 }]];
            if (sql.includes('RELEASE_LOCK')) return [[{ released: 1 }]];
            if (sql.startsWith('SELECT id FROM users')) return [options.missingUser ? [{id:1}] : [{id:1},{id:2}]];
            if (sql.startsWith('SELECT c.id')) return [options.existing ? [{id:23}] : []];
            if (sql.startsWith('SELECT friend_id')) return [options.notFriends ? [{friend_id:2}] : [{friend_id:2},{friend_id:3}]];
            if (sql.startsWith('SELECT 1 FROM conversation_members')) return [options.forbidden ? [] : [{ok:1}]];
            if (/INSERT(?: IGNORE)? INTO conversation_members/.test(sql)) {
                if (options.memberFailure) throw new Error('insert failed');
                return [{ affectedRows: 2 }];
            }
            if (sql.includes('INSERT INTO conversations')) return [{ insertId:23 }];
            if (sql.includes('INSERT INTO notification_jobs')) return [{insertId:1}];
            if (sql.includes('INSERT INTO messages')) {
                if (options.duplicate) throw Object.assign(new Error('duplicate'), { code:'ER_DUP_ENTRY' });
                return [{ insertId:9 }];
            }
            if (sql.startsWith('UPDATE conversations')) {
                if (options.updateFailure) throw new Error('update failed');
                return [{ affectedRows:1 }];
            }
            if (sql.startsWith('SELECT user_id')) return [[{user_id:1},{user_id:2}]];
            if (sql.includes('FROM messages m')) {
                if (sql.includes('client_message_id')) return [[{...message, conversation_id:options.otherRoom ? 8 : 7}]];
                if (sql.includes('WHERE m.id')) return [[message]];
                return [[{...message,id:10},{...message,id:11},{...message,id:12}]];
            }
            if (sql.includes('last_read_message_id')) return [{affectedRows:1}];
            throw new Error('Unexpected SQL: ' + sql);
        }
    };
    const db = { getConnection:async () => connection, query:connection.query };
    const sandbox = { exports:{}, console:{error(){},warn(){}}, Buffer,
        require:key => key === '../lib/outbox' ? require('../src/lib/outbox') : key === '../config/db' ? db : key === '../chat-notifications' ? {notify} : require(key) };
    vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../src/controllers/chat.controller.js'),'utf8'),sandbox);
    const app = {
        locals:{ pushChat:async (recipients,msg) => pushes.push({recipients,msg}) },
        get:() => ({to:room => ({emit:(event,data) => {
            if (options.deliveryFailure) throw new Error('delivery failed');
            events.push({room,event,data});
        }})})
    };
    const req = { user:{id:1}, body:{conversationId:7,content:'hello',messageType:'TEXT'}, params:{conversationId:'7'},query:{},app };
    const res = { code:200,status(code){this.code=code;return this;},json(body){this.body=body;return this;} };
    return {api:sandbox.exports,req,res,calls,events,pushes};
}

test('non-members cannot persist or broadcast messages',async () => {
    const f=fixture({forbidden:true}); await f.api.sendMessage(f.req,f.res);
    assert.equal(f.res.code,403); assert.ok(f.calls.includes('rollback'));
    assert.equal(f.events.length,0); assert.ok(!f.calls.some(c=>c.sql?.includes('INSERT INTO messages')));
});
test('message and conversation update commit before realtime and push delivery',async () => {
    const f=fixture(); await f.api.sendMessage(f.req,f.res);
    assert.equal(f.res.code,201); assert.ok(f.calls.includes('commit')); assert.ok(f.calls.includes('release'));
    assert.ok(f.calls.some(c=>c.sql?.includes('INSERT INTO notification_jobs')));
    assert.equal(f.events.length,0);
});
test('failure during conversation update rolls back and sends no notifications',async () => {
    const f=fixture({updateFailure:true}); await f.api.sendMessage(f.req,f.res);
    assert.equal(f.res.code,500); assert.ok(f.calls.includes('rollback'));
    assert.ok(!f.calls.includes('commit')); assert.equal(f.events.length,0);
});
test('retry returns the stored message without another broadcast or push',async () => {
    const f=fixture({duplicate:true}); f.req.body.clientMessageId='11111111-1111-1111-1111-111111111111';
    await f.api.sendMessage(f.req,f.res);
    assert.equal(f.res.code,200); assert.equal(f.res.body.data.id,9);
    assert.equal(f.events.length,0); assert.equal(f.pushes.length,0);
});
test('retry key cannot be reused in another conversation',async () => {
    const f=fixture({duplicate:true,otherRoom:true}); f.req.body.clientMessageId='11111111-1111-1111-1111-111111111111';
    await f.api.sendMessage(f.req,f.res); assert.equal(f.res.code,409); assert.equal(f.events.length,0);
});
test('delivery errors do not report a committed message as failed',async () => {
    const f=fixture({deliveryFailure:true}); await f.api.sendMessage(f.req,f.res);
    assert.equal(f.res.code,201); assert.ok(f.calls.includes('commit')); assert.ok(!f.calls.includes('rollback'));
});
test('invalid IDs, UUIDs, blank text, oversized content and missing attachments fail before database access',async () => {
    for (const body of [
        {conversationId:-1,content:'hi'}, {conversationId:7,content:'hi',clientMessageId:'bad'},
        {conversationId:7,content:'   '}, {conversationId:7,content:'x'.repeat(65536)},
        {conversationId:7,messageType:'VIDEO'}, {conversationId:7,content:{}}
    ]) {
        const f=fixture(); f.req.body=body; await f.api.sendMessage(f.req,f.res);
        assert.equal(f.res.code,400); assert.equal(f.calls.length,0);
    }
});
test('direct chat creation is atomic and holds a lock for the user pair',async () => {
    const f=fixture(); f.req.body={targetUserId:2}; await f.api.getOrCreateDirectChat(f.req,f.res);
    assert.equal(f.res.code,201); assert.ok(f.calls.includes('commit'));
    const lock=f.calls.find(c=>c.sql?.includes('GET_LOCK'));
    assert.equal(lock.args[0],'orbit_direct_1_2');
    assert.ok(f.calls.some(c=>c.sql?.includes('RELEASE_LOCK'))); assert.ok(f.calls.includes('release'));
});
test('direct chat reuses an existing room and rejects nonexistent users',async () => {
    const f=fixture({existing:true}); f.req.body={targetUserId:2};
    await f.api.getOrCreateDirectChat(f.req,f.res);
    assert.equal(f.res.body.data.conversationId,23);
    assert.ok(!f.calls.some(c=>c.sql?.includes('INSERT INTO conversations')));
    const missing=fixture({missingUser:true}); missing.req.body={targetUserId:2};
    await missing.api.getOrCreateDirectChat(missing.req,missing.res); assert.equal(missing.res.code,404);
});
test('invalid direct targets never acquire a connection',async () => {
    for(const id of [0,-1,1,'2',null]) {
        const f=fixture(); f.req.body={targetUserId:id}; await f.api.getOrCreateDirectChat(f.req,f.res);
        assert.equal(f.res.code,400); assert.equal(f.calls.length,0);
    }
});
test('failed direct membership insert rolls back and releases the pair lock',async () => {
    const f=fixture({memberFailure:true}); f.req.body={targetUserId:2};
    await f.api.getOrCreateDirectChat(f.req,f.res);
    assert.equal(f.res.code,500); assert.ok(f.calls.includes('rollback'));
    assert.ok(f.calls.some(c=>c.sql?.includes('RELEASE_LOCK')));
});
test('group creation requires accepted friends and rolls back on insert failure',async () => {
    for (const options of [{notFriends:true},{memberFailure:true}]) {
        const f=fixture(options); f.req.body={title:'Team',memberIds:[2,3]};
        await f.api.createGroupChat(f.req,f.res);
        assert.equal(f.res.code,options.notFriends?400:500);
        assert.ok(f.calls.includes('rollback')); assert.ok(f.calls.includes('release'));
    }
});
test('group success broadcasts membership after commit',async () => {
    const f=fixture(); f.req.body={title:'Team',memberIds:[2,3]};
    await f.api.createGroupChat(f.req,f.res);
    assert.equal(f.res.code,201); assert.ok(f.calls.includes('commit')); assert.ok(f.calls.some(c=>c.sql?.includes('INSERT INTO notification_jobs')));
});
test('history pagination preserves ascending order and provides a cursor',async () => {
    const f=fixture(); f.req.query={afterId:'9',limit:'2'};
    await f.api.getMessages(f.req,f.res);
    assert.deepEqual(Array.from(f.res.body.data,m=>m.id),[10,11]);
    assert.equal(f.res.body.hasMore,true); assert.equal(f.res.body.nextAfterId,11);
    assert.deepEqual(Array.from(f.calls.at(-1).args),[7,9,3]);
});
test('legacy history still returns all messages without a page limit',async () => {
    const f=fixture(); await f.api.getMessages(f.req,f.res);
    assert.equal(f.res.body.data.length,3); assert.equal(f.res.body.hasMore,undefined);
});
test('history denies non-members and invalid pagination',async () => {
    const f=fixture({forbidden:true}); await f.api.getMessages(f.req,f.res); assert.equal(f.res.code,403);
    const invalid=fixture(); invalid.req.query={limit:'101'}; await invalid.api.getMessages(invalid.req,invalid.res);
    assert.equal(invalid.res.code,400); assert.equal(invalid.calls.length,0);
});
test('read acknowledgement remains monotonic and scoped to a message in the room',async () => {
    const f=fixture(); f.req.body={messageId:9}; await f.api.markRead(f.req,f.res);
    assert.equal(f.res.code,200);
    assert.match(f.calls[0].sql,/GREATEST/); assert.match(f.calls[0].sql,/EXISTS/);
    assert.deepEqual(Array.from(f.calls[0].args),[9,7,1,9,7]);
});

test('chat list keeps history and shows friends without a conversation',async()=>{
    const f=fixture({listFixture:true});await f.api.getConversations(f.req,f.res);
    assert.equal(f.res.code,200);assert.equal(f.res.body.data.length,2);
    assert.equal(f.res.body.data[0].last_message,'Chào');
    assert.equal(f.res.body.data[1].target_user_id,3);assert.equal(f.res.body.data[1].id,-3);
});
