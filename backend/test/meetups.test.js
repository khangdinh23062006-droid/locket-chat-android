const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const express = require('express');

test('meetup creation checks membership and commits chat message together', async t => {
    const calls = [];
    let allowed = false;
    const connection = {
        beginTransaction: async () => calls.push('begin'),
        commit: async () => calls.push('commit'),
        rollback: async () => calls.push('rollback'),
        release: () => calls.push('release'),
        query: async sql => {
            calls.push(sql);
            if (sql.includes('INSERT INTO meetups')) return [{affectedRows: allowed ? 1 : 0, insertId: 77}];
            if (sql.includes('SELECT full_name')) return [[{full_name:'A'}]];
            if (sql.includes('SELECT m.*')) return [[{id:8, sender_id:1, conversation_id:3, sender_name:'A'}]];
            return [{affectedRows:1}];
        }
    };
    const db = {getConnection: async () => connection, query: async () => [[{user_id:1},{user_id:2}]]};
    const middleware = {single: () => (req, res, next) => {
        req.file = {mimetype:'image/jpeg', filename:'test.jpg', path:'test.jpg'}; next();
    }};
    const module = {exports:{}};
    const fakeRequire = key => key === './lib/outbox' ? require('../src/lib/outbox') : key === './config/db' ? db
        : key === './middlewares/auth.middleware' ? (req,res,next) => {req.user={id:1}; next();}
        : key === 'multer' ? Object.assign(() => middleware, {diskStorage: () => ({})})
        : key === 'fs' ? {unlink: (p, callback) => callback(), mkdirSync: () => {}} : require(key);
    vm.runInNewContext(fs.readFileSync(require.resolve('../src/meetups.routes'), 'utf8'), {module, require:fakeRequire, console, Date, Number, __dirname: require('node:path').join(__dirname, '../src')});
    const app = express(); app.use(express.json()); app.set('io', {to: () => ({emit: () => {}})});
    app.use('/meetups', module.exports);
    const server = app.listen(0, '127.0.0.1'); t.after(() => server.close());
    await new Promise(resolve => server.once('listening', resolve));
    const url = 'http://127.0.0.1:' + server.address().port + '/meetups';
    const send = () => fetch(url, {method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({
        conversationId:3,title:'Study',place:'Library',startsAt:Date.now()+3600000,clientRequestId:'11111111-1111-1111-1111-111111111111'
    })});
    assert.equal((await send()).status, 404);
    assert.ok(calls.includes('rollback'));
    allowed = true; calls.length = 0;
    assert.equal((await send()).status, 201);
    assert.ok(calls.some(x => typeof x === 'string' && x.includes('INSERT INTO messages')));
    assert.ok(calls.includes('commit'));
    assert.ok(calls.includes('release'));
});
test('meetup image and responses are unavailable outside the conversation', async t => {
    const db = {query: async () => [[]]};
    const middleware = {single: () => (req,res,next) => next()};
    const module = {exports:{}};
    const mock = key => key === './lib/outbox' ? require('../src/lib/outbox') : key === './config/db' ? db
        : key === './middlewares/auth.middleware' ? (req,res,next) => {req.user={id:99}; next();}
        : key === 'multer' ? Object.assign(() => middleware, {diskStorage: () => ({})})
        : key === 'fs' ? {unlink: (p, cb) => cb(), mkdirSync: () => {}} : require(key);
    vm.runInNewContext(fs.readFileSync(require.resolve('../src/meetups.routes'), 'utf8'),
        {module, require:mock, console, Date, Number, __dirname:require('node:path').join(__dirname, '../src')});
    const app=express(); app.use(express.json()); app.use('/meetups', module.exports);
    const server=app.listen(0, '127.0.0.1'); t.after(()=>server.close());
    await new Promise(resolve=>server.once('listening',resolve));
    const base='http://127.0.0.1:'+server.address().port+'/meetups/4';
    assert.equal((await fetch(base+'/image')).status,404);
    assert.equal((await fetch(base+'/response',{method:'PUT',headers:{'Content-Type':'application/json'},body:JSON.stringify({response:'GOING'})})).status,404);
});
