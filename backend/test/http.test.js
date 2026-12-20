const {test, after} = require('node:test');
const assert = require('node:assert/strict');
const fs = require('node:fs/promises');
const os = require('node:os');
const path = require('node:path');
const jwt = require('jsonwebtoken');
const http = require('node:http');

const directory = require('node:fs').mkdtempSync(path.join(os.tmpdir(),'orbit-http-'));
process.env.UPLOAD_DIR=directory;
process.env.ORBIT_PUSH_ENABLED='false';
const {createApp}=require('../src/app');
const pool=require('../src/config/db');
const token=jwt.sign({id:1},process.env.JWT_SECRET||'locket_chat_super_secret_jwt_key_2026');
after(async()=>{await pool.end(); await fs.rm(directory,{recursive:true,force:true});});
async function server(t,database={query:async()=>[[]]}) {
    const app=createApp({database});
    app.locals.dispatcher={kick(){}};
    const server=http.createServer(app);
    await new Promise((resolve,reject)=>{server.once('error',reject);server.listen(0,'127.0.0.1',resolve);});
    t.after(()=>new Promise(resolve=>{server.close(resolve);server.closeAllConnections();}));
    return 'http://127.0.0.1:'+server.address().port;
}
test('health and readiness distinguish live API from an unavailable or unmigrated database',async t=>{
    let code;
    const base=await server(t,{query:async()=>{if(code)throw Object.assign(new Error('private connection details'),{code});return [[]];}});
    assert.equal((await fetch(base+'/api/health')).status,200);
    assert.equal((await fetch(base+'/api/ready')).status,200);
    code='ER_ACCESS_DENIED_ERROR';
    let response=await fetch(base+'/api/ready');
    assert.equal(response.status,503);assert.equal((await response.json()).code,'DATABASE_UNAVAILABLE');
    code='ER_NO_SUCH_TABLE';
    response=await fetch(base+'/api/ready');
    assert.equal((await response.json()).code,'MIGRATION_REQUIRED');
});
test('malformed JSON, unknown endpoints and extra multipart file fields return JSON errors',async t=>{
    const base=await server(t);
    let response=await fetch(base+'/api/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},body:'{'});
    assert.equal(response.status,400);assert.equal((await response.json()).success,false);
    response=await fetch(base+'/not-an-endpoint');assert.equal(response.status,404);
    assert.equal((await response.json()).code,'NOT_FOUND');
    const form=new FormData();form.append('wrongField',new Blob(['hi']),'a.txt');
    response=await fetch(base+'/api/chat/messages',{method:'POST',headers:{Authorization:'Bearer '+token},body:form});
    assert.equal(response.status,400);assert.equal((await response.json()).code,'INVALID_REQUEST');
    assert.equal((await fs.readdir(directory)).length,0);
});
test('authentication rejects absent, forged and invalid-account tokens before database access',async t=>{
    const base=await server(t);
    assert.equal((await fetch(base+'/api/chat/conversations')).status,401);
    assert.equal((await fetch(base+'/api/chat/conversations',{headers:{Authorization:'Bearer forged'}})).status,403);
    const invalid=jwt.sign({id:-1},process.env.JWT_SECRET||'locket_chat_super_secret_jwt_key_2026');
    assert.equal((await fetch(base+'/api/chat/conversations',{headers:{Authorization:'Bearer '+invalid}})).status,403);
});
test('multipart upload is removed when chat membership is denied',async t=>{
    const previous=pool.getConnection;
    pool.getConnection=async()=>({beginTransaction:async()=>{},rollback:async()=>{},release(){},query:async()=>[[]]});
    t.after(()=>{pool.getConnection=previous;});
    const base=await server(t);
    const form=new FormData();form.append('conversationId','7');form.append('messageType','FILE');
    form.append('file',new Blob(['private text'],{type:'text/plain'}),'notes.txt');
    const response=await fetch(base+'/api/chat/messages',{method:'POST',headers:{Authorization:'Bearer '+token},body:form});
    assert.equal(response.status,403);assert.equal((await fs.readdir(directory)).length,0);
});
test('oversized JSON is rejected with HTTP 413',async t=>{
    const base=await server(t);
    const response=await fetch(base+'/api/auth/login',{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify({value:'x'.repeat(1024*1024)})});
    assert.equal(response.status,413);assert.equal((await response.json()).code,'PAYLOAD_TOO_LARGE');
});

test('invalid registration and login values fail before any SQL or password hashing',async t=>{
    const base=await server(t);
    for(const [route,body] of [
        ['/auth/register',{phoneNumber:{},password:[],fullName:'Test'}],
        ['/auth/register',{phoneNumber:'0900000001',password:'123456',fullName:'   '}],
        ['/auth/register',{phoneNumber:'0900000001',password:'a'.repeat(73),fullName:'Test'}],
        ['/auth/login',{phoneNumber:['0900000001'],password:'123456'}],
        ['/auth/login',{phoneNumber:'0900000001',password:{}}]
    ]){
        const response=await fetch(base+'/api'+route,{method:'POST',headers:{'Content-Type':'application/json'},body:JSON.stringify(body)});
        assert.equal(response.status,400);assert.equal((await response.json()).success,false);
    }
});

test('real multipart parser saves and serves an authorized document upload',async t=>{
    const previous=pool.getConnection,previousQuery=pool.query;
    pool.query=async()=>[[{ok:1}]];
    let saved;
    pool.getConnection=async()=>({beginTransaction:async()=>{},commit:async()=>{},rollback:async()=>{},release(){},
        query:async(sql,args)=>{
            if(sql.startsWith('SELECT 1 FROM conversation_members'))return [[{ok:1}]];
            if(sql.includes('INSERT INTO messages')){
                saved={id:9,conversation_id:7,sender_id:1,message_type:'FILE',file_url:args[4],file_name:args[5],file_size:args[6]};
                return [{insertId:9}];
            }
            if(sql.includes('WHERE m.id'))return [[saved]];
            if(sql.startsWith('SELECT user_id'))return [[{user_id:1},{user_id:2}]];
            return [{affectedRows:1}];
        }});
    t.after(async()=>{pool.getConnection=previous;pool.query=previousQuery;for(const file of await fs.readdir(directory))await fs.unlink(path.join(directory,file));});
    const base=await server(t);
    const form=new FormData();form.append('conversationId','7');form.append('messageType','FILE');
    form.append('file',new Blob(['test notes'],{type:'application/pdf'}),'notes.pdf');
    const response=await fetch(base+'/api/chat/messages',{method:'POST',headers:{Authorization:'Bearer '+token},body:form});
    assert.equal(response.status,201);
    const {data}=await response.json();assert.equal(data.file_name,'notes.pdf');assert.equal(data.file_size,10);
    assert.equal(await (await fetch(base+data.file_url,{headers:{Authorization:'Bearer '+token}})).text(),'test notes');
});
