const {test} = require('node:test');
const assert = require('node:assert/strict');
const {migrate} = require('../src/database/migrate');

function database({initialized = true, failMeetups = false} = {}) {
    const columns=new Set(initialized?['users.id','conversation_members.last_read_message_id','messages.client_message_id']:[]);
    const applied=new Set(), calls=[];
    let index=initialized;
    return {applied,calls, async query(sql,args=[]) {
        calls.push(sql);
        if(sql.includes('GET_LOCK')) return [[{acquired:1}]];
        if(sql.includes('RELEASE_LOCK')) return [[{released:1}]];
        if(sql.includes('information_schema.COLUMNS')) return [columns.has(args.join('.'))?[{ok:1}]:[]];
        if(sql==='SELECT name FROM schema_migrations') return [[...applied].map(name=>({name}))];
        if(sql.startsWith('INSERT INTO schema_migrations')) {applied.add(args[0]);return [{}];}
        if(sql.startsWith('SHOW INDEX')) return [index?[{Key_name:'uq_message_client'}]:[]];
        if(sql.startsWith('ALTER TABLE')) {
            if(sql.includes('last_read_message_id')) columns.add('conversation_members.last_read_message_id');
            if(sql.includes('ADD COLUMN client_message_id')) columns.add('messages.client_message_id');
            if(sql.includes('ADD UNIQUE KEY')) index=true;
        }
        if(sql.includes('CREATE TABLE IF NOT EXISTS users')) columns.add('users.id');
        if(failMeetups&&sql.includes('CREATE TABLE IF NOT EXISTS meetups')) throw new Error('DDL failed');
        return [{}];
    }};
}
test('fresh setup initializes all feature schemas without demo data or a hard-coded database',async()=>{
    const db=database({initialized:false}); await migrate(db,{initialize:true,log(){}});
    assert.equal(db.applied.size,8);
    assert.ok(db.calls.some(s=>s.includes('CREATE TABLE IF NOT EXISTS meetups')));
    assert.ok(!db.calls.some(s=>/CREATE DATABASE|^USE |INSERT INTO users|INSERT INTO messages/.test(s)));
});
test('migration is repeatable and tolerates a previously applied manual chat migration',async()=>{
    const db=database(); await migrate(db,{log(){}});
    assert.ok(!db.calls.some(s=>s.startsWith('ALTER TABLE') && /last_read_message_id|client_message_id/.test(s)));
    db.calls.length=0; await migrate(db,{log(){}});
    assert.equal(db.applied.size,8);
    assert.ok(!db.calls.some(s=>s.startsWith('ALTER TABLE')||s.includes('CREATE TABLE IF NOT EXISTS meetups')));
});
test('failed DDL is not recorded and releases the schema lock for retry',async()=>{
    const db=database({failMeetups:true});
    await assert.rejects(migrate(db,{log(){}}),/DDL failed/);
    assert.ok(!db.applied.has('004_meetups.sql'));
    assert.match(db.calls.at(-1),/RELEASE_LOCK/);
});
test('existing databases without core tables receive a useful setup error',async()=>{
    const db=database({initialized:false});
    await assert.rejects(migrate(db,{log(){}}),/db:setup/);
    assert.match(db.calls.at(-1),/RELEASE_LOCK/);
});
