const test = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');

test('photo push targets accepted friends and drops only invalid device registrations', async () => {
    const queries = [];
    const delivered = [];
    const db = { async query(sql, args) {
        queries.push([sql, args]);
        if (sql.includes('FROM friendships')) return [[{user_id: 7}]];
        if (sql.includes('FROM push_devices WHERE user_id IN')) return [[{user_id: 7, token: 'old'}, {user_id: 7, token: 'live'}]];
        return [{}];
    }};
    const router = {use() {}, put() {}, delete() {}};
    const modules = {
        express: {Router: () => router}, './config/db': db, './middlewares/auth.middleware': () => {},
        'firebase-admin/app': {initializeApp() {}, applicationDefault() {}},
        'firebase-admin/messaging': { getMessaging: () => ({async sendEach(batch) {
            delivered.push(...batch);
            return {responses: [{error: {code: 'messaging/registration-token-not-registered'}}, {success: true}]};
        }}) }
    };
    const sandbox = {require: key => modules[key], module: {}, console, process: {env: {ORBIT_PUSH_ENABLED: 'true'}}};
    vm.runInNewContext(fs.readFileSync(path.join(__dirname, '../src/push.js'), 'utf8'), sandbox);
    const app = {use() {}, locals: {}};
    sandbox.module.exports(app);
    await app.locals.pushPhoto(3, {id: 9, sender_name: 'A', image_url: '/uploads/a.jpg'});
    assert.match(queries[0][0], /status='ACCEPTED'/);
    assert.equal(delivered.length, 2);
    assert.equal(delivered[1].data.owner, '7');
    assert.equal(delivered[1].data.id, '9');
    assert.equal(delivered[1].data.image, '/uploads/a.jpg');
    assert.deepEqual(Array.from(queries.at(-1)[1]), ['old', 7]);
});

test('temporary FCM failures propagate to the persistent retry worker', async () => {
    const queries=[];
    const db={query:async(sql,args)=>{queries.push({sql,args});return [[{user_id:7,token:'retry-token'}]];}};
    const router={use(){},put(){},delete(){}};
    const modules={
        express:{Router:()=>router},'./config/db':db,'./middlewares/auth.middleware':()=>{},
        'firebase-admin/app':{initializeApp(){},applicationDefault(){}},
        'firebase-admin/messaging':{getMessaging:()=>({sendEach:async()=>({responses:[{error:{code:'messaging/server-unavailable'}}]})})}
    };
    const sandbox={require:key=>modules[key],module:{},console,process:{env:{ORBIT_PUSH_ENABLED:'true'}}};
    vm.runInNewContext(fs.readFileSync(path.join(__dirname,'../src/push.js'),'utf8'),sandbox);
    const app={use(){},locals:{}};sandbox.module.exports(app);
    await assert.rejects(app.locals.pushChat([7],{id:9,conversation_id:3,sender_name:'A'}),{code:'messaging/server-unavailable'});
    assert.ok(!queries.some(q=>q.sql.startsWith('DELETE')));
});
