// Explicit opt-in: npm run test:db. Creates and deletes ONLY its own temporary test database.
const {test}=require('node:test');
const assert=require('node:assert/strict');
const mysql=require('mysql2/promise');
const http=require('node:http');
const fs=require('node:fs/promises');
const os=require('node:os');
const path=require('node:path');
const {Server}=require('socket.io');
const {io:client}=require('socket.io-client');
const {databaseConfig}=require('../src/config/database');
const {migrate}=require('../src/database/migrate');

test('MySQL + HTTP + Socket.IO integration',{timeout:60000},async t=>{
    const config=databaseConfig();
    let admin;
    try { admin=await mysql.createConnection({...config,database:undefined}); }
    catch(error) { throw new Error('Cannot connect to MySQL ('+error.code+'). Configure backend/.env before running test:db.'); }
    const name='orbit_backend_test_'+process.pid+'_'+Date.now();
    assert.match(name,/^orbit_backend_test_[0-9]+_[0-9]+$/);
    try { await admin.query('CREATE DATABASE ?? CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci',[name]); }
    catch (error) { await admin.end(); throw error; }
    let pool,io,server,files,dispatcher;
    const sockets=[];
    t.after(async()=>{
        if(dispatcher)await dispatcher.stop();
        for(const socket of sockets) socket.disconnect();
        if(io) await new Promise(resolve=>io.close(resolve));
        else if(server) await new Promise(resolve=>server.close(resolve));
        if(pool) await pool.end();
        if(files) await fs.rm(files,{recursive:true,force:true});
        // name was generated above and CREATE DATABASE (without IF NOT EXISTS) succeeded.
        try { await admin.query('DROP DATABASE ??',[name]); } finally { await admin.end(); }
    });
    await admin.query('USE ??',[name]);
    await t.test('fresh setup and migration rerun are safe',async()=>{
        await migrate(admin,{initialize:true,log(){}});
        await migrate(admin,{log(){}});
        const [versions]=await admin.query('SELECT name FROM schema_migrations');
        assert.equal(versions.length,8);
    });
    process.env.DB_NAME=name;
    process.env.ORBIT_PUSH_ENABLED='false';
    files=await fs.mkdtemp(path.join(os.tmpdir(),'orbit-db-'));
    process.env.UPLOAD_DIR=files;
    const {createApp}=require('../src/app');
    pool=require('../src/config/db');
    const app=createApp();dispatcher=app.locals.dispatcher;server=http.createServer(app);io=new Server(server);
    app.set('io',io);require('../src/sockets/chat.socket')(io);
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
    const base='http://127.0.0.1:'+server.address().port;
    async function request(route,token,body,method='POST') {
        const headers=token?{Authorization:'Bearer '+token}:{};
        if(body!==undefined) headers['Content-Type']='application/json';
        const response=await fetch(base+'/api'+route,{method,headers,body:body===undefined?undefined:JSON.stringify(body)});
        const data=await response.json();
        return {status:response.status,body:data};
    }
    const users=[];
    await t.test('register users and authenticate over HTTP',async()=>{
        for(let i=1;i<=6;i++){
            const result=await request('/auth/register',null,{phoneNumber:'090000000'+i,password:'test-password-123',fullName:'Test '+i});
            assert.equal(result.status,201);users.push(result.body.data);
        }
        const login=await request('/auth/login',null,{phoneNumber:'0900000001',password:'test-password-123'});
        assert.equal(login.status,200);
        assert.equal((await request('/auth/login',null,{phoneNumber:'0900000001',password:'wrong-password'})).status,401);
        for(const target of [users[1],users[2]]) {
            assert.equal((await request('/users/friends',users[0].token,{friendId:target.user.id})).status,200);
        }
    });
    let direct;
    await t.test('simultaneous direct chat requests create exactly one room',async()=>{
        const replies=await Promise.all(Array.from({length:8},(_,i)=>request('/chat/direct',users[i%2].token,{targetUserId:users[1-i%2].user.id})));
        for(const result of replies) assert.ok([200,201].includes(result.status));
        const ids=new Set(replies.map(result=>result.body.data.conversationId));
        assert.equal(ids.size,1);direct=[...ids][0];
        const [[count]]=await admin.query("SELECT COUNT(*) AS n FROM conversations WHERE type='DIRECT'");
        assert.equal(count.n,1);
    });
    let messageId;
    await t.test('concurrent retries persist once and deliver one realtime message',async()=>{
        const socket=client(base,{auth:{token:users[1].token},transports:['websocket'],reconnection:false});
        sockets.push(socket);
        await new Promise((resolve,reject)=>{socket.once('connect',resolve);socket.once('connect_error',reject);});
        const messages=[];socket.on('new_message',msg=>messages.push(msg));
        const body={conversationId:direct,content:'hello',messageType:'TEXT',clientMessageId:'11111111-1111-1111-1111-111111111111'};
        const replies=await Promise.all(Array.from({length:8},()=>request('/chat/messages',users[0].token,body)));
        assert.equal(replies.filter(result=>result.status===201).length,1);
        assert.equal(replies.filter(result=>result.status===200).length,7);
        const [[count]]=await admin.query('SELECT COUNT(*) AS n FROM messages');
        assert.equal(count.n,1);messageId=replies[0].body.data.id;
        await app.locals.dispatcher.runOnce();
        await new Promise(resolve=>setTimeout(resolve,100));
        assert.equal(messages.length,1);
    });
    await t.test('unread counters and paged history agree with read acknowledgement',async()=>{
        let conversations=await request('/chat/conversations',users[1].token,undefined,'GET');
        assert.equal(conversations.body.data[0].unread_count,1);
        assert.equal((await request('/chat/conversations/'+direct+'/read',users[1].token,{messageId})).status,200);
        conversations=await request('/chat/conversations',users[1].token,undefined,'GET');
        assert.equal(conversations.body.data[0].unread_count,0);
        const history=await request('/chat/conversations/'+direct+'/messages?afterId=0&limit=1',users[1].token,undefined,'GET');
        assert.equal(history.body.data[0].id,messageId);assert.equal(history.body.hasMore,false);
        assert.equal((await request('/chat/conversations/'+direct+'/messages',users[3].token,undefined,'GET')).status,403);
    });
    await t.test('groups contain the creator and both selected friends',async()=>{
        const group=await request('/chat/group',users[0].token,{title:'Study',memberIds:[users[1].user.id,users[2].user.id]});
        assert.equal(group.status,201);
        const [members]=await admin.query('SELECT user_id,role FROM conversation_members WHERE conversation_id=?',[group.body.data.conversationId]);
        assert.equal(members.length,3);assert.equal(members.find(m=>m.user_id===users[0].user.id).role,'ADMIN');
        assert.equal((await request('/chat/group',users[0].token,{title:'Other',memberIds:[users[1].user.id,users[3].user.id]})).status,400);
    });
    await t.test('file upload/download works and a retry leaves no orphan file',async()=>{
        const upload=async()=>{
            const form=new FormData();form.append('conversationId',String(direct));form.append('messageType','FILE');
            form.append('clientMessageId','22222222-2222-2222-2222-222222222222');
            form.append('file',new Blob(['test document'],{type:'application/pdf'}),'notes.pdf');
            const response=await fetch(base+'/api/chat/messages',{method:'POST',headers:{Authorization:'Bearer '+users[0].token},body:form});
            return {status:response.status,body:await response.json()};
        };
        const first=await upload();assert.equal(first.status,201);
        const again=await upload();assert.equal(again.status,200);
        assert.equal(again.body.data.id,first.body.data.id);
        assert.equal((await fs.readdir(files)).length,1);
        assert.equal(await (await fetch(base+first.body.data.file_url,{headers:{Authorization:'Bearer '+users[1].token}})).text(),'test document');
    });
    await t.test('friendship failure rolls back both directions',async()=>{
        const a=users[4].user.id,b=users[5].user.id;
        await admin.query(`CREATE TRIGGER reject_test_friend BEFORE INSERT ON friendships FOR EACH ROW BEGIN IF NEW.user_id=${b} AND NEW.friend_id=${a} THEN SIGNAL SQLSTATE '45000' SET MESSAGE_TEXT='fixture failure'; END IF; END`);
        try{
            assert.equal((await request('/users/friends',users[4].token,{friendId:b})).status,500);
            const [[count]]=await admin.query('SELECT COUNT(*) AS n FROM friendships WHERE (user_id=? AND friend_id=?) OR (user_id=? AND friend_id=?)',[a,b,b,a]);assert.equal(count.n,0);
        }finally{await admin.query('DROP TRIGGER reject_test_friend');}
        assert.equal((await request('/users/friends',users[4].token,{friendId:b})).status,200);
        const [[count]]=await admin.query('SELECT COUNT(*) AS n FROM friendships WHERE (user_id=? AND friend_id=?) OR (user_id=? AND friend_id=?)',[a,b,b,a]);assert.equal(count.n,2);
    });
    await t.test('private chat attachments require membership and cannot be laundered through MOMENT',async()=>{
        const [rows]=await admin.query("SELECT file_url FROM messages WHERE message_type='FILE' LIMIT 1");
        const url=rows[0].file_url;
        assert.equal((await fetch(base+url)).status,401);
        assert.equal((await fetch(base+url,{headers:{Authorization:'Bearer '+users[3].token}})).status,404);
        const room=await request('/chat/direct',users[3].token,{targetUserId:users[0].user.id});
        const forged=await request('/chat/messages',users[3].token,{conversationId:room.body.data.conversationId,messageType:'MOMENT',content:'forged reference',fileUrl:url});
        assert.equal(forged.status,403);
        assert.equal((await fetch(base+url,{headers:{Authorization:'Bearer '+users[3].token}})).status,404);
        assert.equal((await fetch(base+url,{headers:{Authorization:'Bearer '+users[1].token}})).status,200);
    });
    await t.test('feed filters, reactions and photo downloads all enforce friendship',async()=>{
        const form=new FormData();form.append('caption','Private friend photo');form.append('image',new Blob(['image fixture'],{type:'image/jpeg'}),'test.jpg');
        const response=await fetch(base+'/api/locket/moment',{method:'POST',headers:{Authorization:'Bearer '+users[0].token},body:form});
        assert.equal(response.status,201);const moment=(await response.json()).data;
        let feed=await request('/locket/feed?userId='+users[0].user.id,users[3].token,undefined,'GET');assert.equal(feed.body.data.length,0);
        feed=await request('/locket/feed?userId='+users[0].user.id,users[1].token,undefined,'GET');assert.equal(feed.body.data[0].id,moment.id);
        assert.equal((await request('/locket/react',users[3].token,{momentId:moment.id,emoji:'hi'})).status,404);
        assert.equal((await request('/locket/react',users[1].token,{momentId:moment.id,emoji:'hi'})).status,200);
        assert.equal((await fetch(base+moment.image_url,{headers:{Authorization:'Bearer '+users[3].token}})).status,404);
        assert.equal((await fetch(base+moment.image_url,{headers:{Authorization:'Bearer '+users[1].token}})).status,200);
    });
    await t.test('group management enforces roles and transfers admin when the last admin leaves',async()=>{
        const created=await request('/chat/group',users[0].token,{title:'Managed group',memberIds:[users[1].user.id,users[2].user.id]});
        const room=created.body.data.conversationId,prefix='/chat/conversations/'+room;
        assert.equal((await request(prefix,users[1].token,{title:'Wrong'},'PATCH')).status,403);
        assert.equal((await request(prefix,users[0].token,{title:'Renamed'},'PATCH')).status,200);
        assert.equal((await request(prefix+'/members',users[0].token,{memberIds:[users[3].user.id]})).status,400);
        assert.equal((await request('/users/friends',users[0].token,{friendId:users[3].user.id})).status,200);
        assert.equal((await request(prefix+'/members',users[0].token,{memberIds:[users[3].user.id]})).status,200);
        const form=new FormData();form.append('conversationId',String(room));form.append('messageType','FILE');form.append('file',new Blob(['group private']),'group.txt');
        const upload=await fetch(base+'/api/chat/messages',{method:'POST',headers:{Authorization:'Bearer '+users[0].token},body:form});const file=(await upload.json()).data;
        assert.equal((await request(prefix+'/members/'+users[3].user.id,users[0].token,undefined,'DELETE')).status,200);
        assert.equal((await request(prefix+'/members',users[3].token,undefined,'GET')).status,404);
        assert.equal((await fetch(base+file.file_url,{headers:{Authorization:'Bearer '+users[3].token}})).status,404);
        assert.equal((await request('/chat/messages/'+file.id,users[0].token,undefined,'DELETE')).status,200);
        assert.equal((await fetch(base+file.file_url,{headers:{Authorization:'Bearer '+users[0].token}})).status,404);
        assert.equal((await request(prefix+'/members/'+users[0].user.id,users[0].token,{role:'MEMBER'},'PATCH')).status,409);
        assert.equal((await request(prefix+'/leave',users[0].token,{})).status,200);
        const members=await request(prefix+'/members',users[1].token,undefined,'GET');
        assert.equal(members.body.data.find(m=>m.user_id===users[1].user.id).role,'ADMIN');
    });
    await t.test('message edit, literal search, recall and retry never resurrect content',async()=>{
        assert.equal((await request('/chat/messages/'+messageId,users[1].token,{content:'stolen edit'},'PATCH')).status,403);
        assert.equal((await request('/chat/messages/'+messageId,users[0].token,{content:'Edited 100% literal'},'PATCH')).status,200);
        const search=await request('/chat/conversations/'+direct+'/messages/search?q='+encodeURIComponent('100%'),users[1].token,undefined,'GET');
        assert.equal(search.body.data.length,1);assert.equal(search.body.data[0].content,'Edited 100% literal');
        assert.equal((await request('/chat/messages/'+messageId,users[0].token,undefined,'DELETE')).status,200);
        assert.equal((await request('/chat/messages/'+messageId,users[0].token,{content:'restore'},'PATCH')).status,409);
        const replay=await request('/chat/messages',users[0].token,{conversationId:direct,content:'hello',messageType:'TEXT',clientMessageId:'11111111-1111-1111-1111-111111111111'});
        assert.equal(replay.status,200);assert.ok(replay.body.data.deleted_at);assert.equal(replay.body.data.file_url,null);
        await app.locals.dispatcher.idle();
    });
    await t.test('persistent notification jobs retry failures after a worker restart',async()=>{
        await app.locals.dispatcher.idle();
        app.locals.pushChat=async()=>{throw Object.assign(new Error('FCM unavailable'),{code:'messaging/server-unavailable'});};
        const sent=await request('/chat/messages',users[0].token,{conversationId:direct,messageType:'TEXT',content:'retry push'});
        assert.equal(sent.status,201);await app.locals.dispatcher.idle();
        const [[job]]=await admin.query("SELECT * FROM notification_jobs WHERE dedupe_key=?",['chat:'+sent.body.data.id]);
        assert.equal(job.delivered_at,null);assert.equal(job.attempts,1);assert.equal(job.locked_at,null);
        let deliveries=0;
        const restarted=require('../src/lib/outbox').createDispatcher({db:pool,getIO:()=>io,getPush:()=>({pushChat:async()=>{deliveries++;}})});
        await admin.query('UPDATE notification_jobs SET available_at=UTC_TIMESTAMP(3) WHERE id=?',[job.id]);
        await restarted.runOnce();
        const [[finished]]=await admin.query('SELECT delivered_at,attempts FROM notification_jobs WHERE id=?',[job.id]);
        assert.ok(finished.delivered_at);assert.equal(finished.attempts,2);assert.equal(deliveries,1);
        delete app.locals.pushChat;
    });
    let privateSpace,publicSpace,postId;
    await t.test('spaces distinguish public metadata from private membership approval',async()=>{
        const created=await request('/spaces',users[0].token,{name:'Private study',visibility:'PRIVATE'});
        assert.equal(created.status,201);privateSpace=created.body.data.id;
        assert.equal((await request('/spaces/'+privateSpace,users[1].token,undefined,'GET')).status,404);
        const join=await request('/spaces/'+privateSpace+'/join',users[1].token,{});
        assert.equal(join.body.data.status,'PENDING');
        assert.equal((await request('/spaces/'+privateSpace+'/posts',users[1].token,undefined,'GET')).status,404);
        assert.equal((await request('/spaces/'+privateSpace+'/requests/'+users[1].user.id,users[2].token,{status:'APPROVED'},'PATCH')).status,404);
        assert.equal((await request('/spaces/'+privateSpace+'/requests/'+users[1].user.id,users[0].token,{status:'APPROVED'},'PATCH')).status,200);
        assert.equal((await request('/spaces/'+privateSpace+'/posts',users[1].token,undefined,'GET')).status,200);
        const publicResult=await request('/spaces',users[0].token,{name:'Public study'});
        publicSpace=publicResult.body.data.id;
        assert.equal((await request('/spaces/'+publicSpace,users[2].token,undefined,'GET')).status,200);
        assert.equal((await request('/spaces/'+publicSpace+'/posts',users[2].token,undefined,'GET')).status,404);
        assert.equal((await request('/spaces/'+publicSpace+'/join',users[2].token,{})).body.data.status,'JOINED');
        assert.equal((await request('/spaces/'+publicSpace+'/join',users[1].token,{})).body.data.status,'JOINED');
    });
    await t.test('space posts/comments/search and notifications enforce author and member permissions',async()=>{
        const created=await request('/spaces/'+privateSpace+'/posts',users[1].token,{body:'Study post about Java'});
        assert.equal(created.status,201);postId=created.body.data.id;
        assert.equal((await request('/spaces/'+privateSpace+'/posts/'+postId,users[2].token,undefined,'GET')).status,404);
        assert.equal((await request('/spaces/'+privateSpace+'/posts/'+postId,users[1].token,{body:'Edited Java post'},'PATCH')).status,200);
        const comment=await request('/spaces/'+privateSpace+'/posts/'+postId+'/comments',users[0].token,{body:'Owner comment'});assert.equal(comment.status,201);
        assert.equal((await request('/spaces/'+privateSpace+'/posts/'+postId+'/comments/'+comment.body.data.id,users[1].token,{body:'not mine'},'PATCH')).status,403);
        const search=await request('/spaces/'+privateSpace+'/posts?q=Java',users[1].token,undefined,'GET');assert.equal(search.body.data.length,1);
        const global=await request('/spaces/search/posts?q=Java',users[1].token,undefined,'GET');assert.equal(global.body.data.length,1);
        const hidden=await request('/spaces/search/posts?q=Java',users[2].token,undefined,'GET');assert.equal(hidden.body.data.length,0);
        let notifications=await request('/notifications',users[0].token,undefined,'GET');assert.ok(notifications.body.unread>=1);
        const notification=notifications.body.data.find(n=>n.kind==='POST'&&n.resource_id===postId);
        assert.equal((await request('/notifications/'+notification.id+'/read',users[1].token,{})).status,404);
        assert.equal((await request('/notifications/'+notification.id+'/read',users[0].token,{})).status,200);
    });
    await t.test('space documents are private and removal immediately revokes download and notification access',async()=>{
        const form=new FormData();form.append('file',new Blob(['space notes'],{type:'application/pdf'}),'space.pdf');
        const response=await fetch(base+'/api/spaces/'+privateSpace+'/documents',{method:'POST',headers:{Authorization:'Bearer '+users[0].token},body:form});
        assert.equal(response.status,201);const doc=(await response.json()).data;
        assert.equal((await fetch(base+doc.file_url,{headers:{Authorization:'Bearer '+users[1].token}})).status,200);
        assert.equal((await fetch(base+doc.file_url,{headers:{Authorization:'Bearer '+users[2].token}})).status,404);
        assert.equal((await request('/spaces/'+privateSpace+'/members/'+users[1].user.id,users[0].token,undefined,'DELETE')).status,200);
        assert.equal((await fetch(base+doc.file_url,{headers:{Authorization:'Bearer '+users[1].token}})).status,404);
        const notifications=await request('/notifications',users[1].token,undefined,'GET');
        assert.ok(notifications.body.data.every(n=>n.space_id!==privateSpace));
        const notifications2=await request('/spaces/'+privateSpace+'/posts/'+postId,users[1].token,undefined,'GET');assert.equal(notifications2.status,404);
    });
    await t.test('events, tasks and polls enforce membership, ownership and one vote per account',async()=>{
        const prefix='/spaces/'+publicSpace;
        const event=await request(prefix+'/events',users[0].token,{title:'Study session',place:'Library',startsAt:Date.now()+3600000,endsAt:Date.now()+7200000});assert.equal(event.status,201);
        assert.equal((await request(prefix+'/events/'+event.body.data.id,users[1].token,{title:'hijack'},'PATCH')).status,403);
        const poll=await request(prefix+'/polls',users[0].token,{question:'When?',options:['Morning','Evening']});assert.equal(poll.status,201);
        const details=await request(prefix+'/polls/'+poll.body.data.id,users[1].token,undefined,'GET'),options=details.body.data.options;
        for(const option of options)assert.equal((await request(prefix+'/polls/'+poll.body.data.id+'/vote',users[1].token,{optionId:option.id},'PUT')).status,200);
        const results=await request(prefix+'/polls/'+poll.body.data.id,users[0].token,undefined,'GET');
        assert.equal(results.body.data.options.reduce((sum,o)=>sum+o.votes,0),1);
        const otherPoll=await request(prefix+'/polls',users[0].token,{question:'Other poll',options:['A','B']});
        const otherOptions=await request(prefix+'/polls/'+otherPoll.body.data.id,users[0].token,undefined,'GET');
        assert.equal((await request(prefix+'/polls/'+poll.body.data.id+'/vote',users[1].token,{optionId:otherOptions.body.data.options[0].id},'PUT')).status,400);
        assert.equal((await request(prefix+'/polls/'+otherPoll.body.data.id,users[1].token,undefined,'DELETE')).status,403);
        assert.equal((await request(prefix+'/polls/'+otherPoll.body.data.id,users[0].token,undefined,'DELETE')).status,200);
        assert.equal((await request(prefix+'/polls/'+poll.body.data.id+'/close',users[0].token,{})).status,200);
        assert.equal((await request(prefix+'/polls/'+poll.body.data.id+'/vote',users[1].token,{optionId:options[0].id},'PUT')).status,409);
        const task=await request(prefix+'/tasks',users[0].token,{title:'Prepare slides',assigneeId:users[1].user.id});assert.equal(task.status,201);
        assert.equal((await request(prefix+'/tasks/'+task.body.data.id,users[2].token,{status:'DONE'},'PATCH')).status,403);
        assert.equal((await request(prefix+'/tasks/'+task.body.data.id,users[1].token,{status:'DONE'},'PATCH')).status,200);
        assert.equal((await request(prefix+'/tasks/'+task.body.data.id,users[1].token,{assigneeId:users[2].user.id},'PATCH')).status,403);
    });
    await t.test('space ownership transfer, leaving and archiving retain a single owner',async()=>{
        const prefix='/spaces/'+publicSpace;
        assert.equal((await request(prefix+'/members/'+users[1].user.id,users[0].token,{role:'ADMIN'},'PATCH')).status,200);
        assert.equal((await request(prefix+'/owner',users[1].token,{userId:users[1].user.id},'PATCH')).status,403);
        assert.equal((await request(prefix+'/owner',users[0].token,{userId:users[1].user.id},'PATCH')).status,200);
        assert.equal((await request(prefix,users[0].token,undefined,'DELETE')).status,403);
        assert.equal((await request(prefix+'/leave',users[1].token,{})).status,200);
        const members=await request(prefix+'/members',users[0].token,undefined,'GET');assert.equal(members.body.data.filter(m=>m.role==='OWNER').length,1);
        const tasks=await request(prefix+'/tasks',users[0].token,undefined,'GET');assert.ok(tasks.body.data.every(task=>task.assignee_id!==users[1].user.id));
        assert.equal((await request(prefix,users[0].token,undefined,'DELETE')).status,200);
        assert.equal((await request(prefix+'/posts',users[2].token,undefined,'GET')).status,404);
    });

    await t.test('expired worker leases recover and parallel workers claim a job once',async()=>{
        await app.locals.dispatcher.idle();
        const [leased]=await admin.query("INSERT INTO notification_jobs(kind,resource_id,dedupe_key,payload,available_at,locked_at,lock_token,attempts) VALUES ('conversation',1,'expired-lease',?,UTC_TIMESTAMP(3),DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 3 MINUTE),'old-token',1)",[JSON.stringify({members:[users[0].user.id]})]);
        const worker=require('../src/lib/outbox').createDispatcher({db:pool,getIO:()=>io});
        await worker.runOnce();
        const [[recovered]]=await admin.query('SELECT attempts,delivered_at FROM notification_jobs WHERE id=?',[leased.insertId]);
        assert.equal(recovered.attempts,2);assert.ok(recovered.delivered_at);
        const message=await request('/chat/messages',users[0].token,{conversationId:direct,content:'worker race',messageType:'TEXT'});
        await app.locals.dispatcher.idle();
        const [created]=await admin.query("INSERT INTO notification_jobs(kind,resource_id,dedupe_key,available_at) VALUES ('chat',?,'parallel-workers',UTC_TIMESTAMP(3))",[message.body.data.id]);
        let calls=0;
        const options={db:pool,getPush:()=>({pushChat:async()=>{calls++;await new Promise(resolve=>setTimeout(resolve,50));}})};
        const first=require('../src/lib/outbox').createDispatcher(options),second=require('../src/lib/outbox').createDispatcher(options);
        await Promise.all([first.runOnce(),second.runOnce()]);
        const [[delivered]]=await admin.query('SELECT attempts,delivered_at FROM notification_jobs WHERE id=?',[created.insertId]);
        assert.equal(calls,1);assert.equal(delivered.attempts,1);assert.ok(delivered.delivered_at);
    });

    await t.test('setup and partially recorded migration reruns preserve populated databases',async()=>{
        const [[before]]=await admin.query('SELECT (SELECT COUNT(*) FROM users) AS users,(SELECT COUNT(*) FROM messages) AS messages,(SELECT COUNT(*) FROM spaces) AS spaces');
        await admin.query("DELETE FROM schema_migrations WHERE name='005_delivery_and_messages.sql'");
        await migrate(admin,{initialize:true,log(){}});
        const [[after]]=await admin.query('SELECT (SELECT COUNT(*) FROM users) AS users,(SELECT COUNT(*) FROM messages) AS messages,(SELECT COUNT(*) FROM spaces) AS spaces');
        assert.deepEqual(after,before);
        const [versions]=await admin.query('SELECT name FROM schema_migrations');assert.equal(versions.length,8);
    });

    await t.test('main profile fields save and remain readable through auth/me',async()=>{
        const updated=await request('/users/profile',users[0].token,{fullName:'Profile Tester',phoneNumber:'0933333333',birthDate:'2000-04-12',bio:'Merged profile'},'PUT');
        assert.equal(updated.status,200);
        const profile=await request('/auth/me',users[0].token,undefined,'GET');
        assert.equal(profile.status,200);assert.equal(profile.body.data.birth_date,'2000-04-12');
        assert.equal(profile.body.data.phone_number,'0933333333');assert.equal(profile.body.data.full_name,'Profile Tester');
        assert.equal((await request('/users/profile',users[0].token,{birthDate:'2000-02-31'},'PUT')).status,400);
        assert.equal((await request('/users/profile',users[0].token,{phoneNumber:'0900000002'},'PUT')).status,409);
        assert.equal((await request('/auth/login',null,{phoneNumber:'0933333333',password:'test-password-123'})).status,200);
    });
    await t.test('main group settings endpoints work with the existing management APIs',async()=>{
        const created=await request('/chat/group',users[0].token,{title:'UI settings',memberIds:[users[1].user.id,users[2].user.id]});
        const prefix='/chat/groups/'+created.body.data.conversationId;
        assert.equal((await request(prefix+'/name',users[1].token,{title:'Wrong'},'PUT')).status,403);
        assert.equal((await request(prefix+'/name',users[0].token,{title:'UI renamed'},'PUT')).status,200);
        assert.equal((await request('/users/friends',users[0].token,{friendId:users[5].user.id})).status,200);
        assert.equal((await request(prefix+'/members',users[0].token,{memberId:users[5].user.id})).status,200);
        const settings=await request(prefix+'/settings',users[0].token,undefined,'GET');
        assert.equal(settings.body.data.title,'UI renamed');assert.equal(settings.body.data.role,'ADMIN');
        assert.ok(settings.body.data.memberIds.includes(users[5].user.id));
        assert.equal((await request(prefix+'/members',users[0].token,{memberId:users[5].user.id})).status,409);
    });
    await t.test('main photo calendar returns only the signed-in users photos for allowed months',async()=>{
        const now=new Date(),month=now.getFullYear()+'-'+String(now.getMonth()+1).padStart(2,'0');
        const calendar=await request('/locket/feed?calendarMonth='+month,users[0].token,undefined,'GET');
        assert.equal(calendar.status,200);assert.ok(calendar.body.data.length>0);
        assert.ok(calendar.body.data.every(photo=>photo.sender_id===users[0].user.id));
        assert.equal((await request('/locket/feed?calendarMonth=bad',users[0].token,undefined,'GET')).status,400);
        assert.equal((await request('/locket/feed?calendarMonth=2000-01',users[0].token,undefined,'GET')).status,400);
    });

    await t.test('call signaling authorizes real direct memberships and rejects group calls on direct endpoint',async()=>{
        async function connect(user) {
            const socket=client(base,{auth:{token:user.token},transports:['websocket'],forceNew:true,reconnection:false}); sockets.push(socket);
            await new Promise((resolve,reject)=>{socket.once('connect',resolve);socket.once('connect_error',reject);});
            await emit(socket,'call:presence',{available:true});return socket;
        }
        function emit(socket,event,body) { return new Promise((resolve,reject)=>socket.timeout(2500).emit(event,body,(error,reply)=>error?reject(error):resolve(reply))); }
        const caller=await connect(users[0]),callee=await connect(users[1]),stranger=await connect(users[3]);
        assert.equal((await emit(stranger,'call:start',{conversationId:direct,mode:'audio'})).code,'FORBIDDEN');
        const group=await request('/chat/group',users[0].token,{title:'No group calling',memberIds:[users[1].user.id,users[2].user.id]});
        assert.equal((await emit(caller,'call:start',{conversationId:group.body.data.conversationId,mode:'video'})).code,'FORBIDDEN');
        const call=await emit(caller,'call:start',{conversationId:direct,mode:'audio'});assert.equal(call.ok,true);
        assert.equal((await emit(callee,'call:accept',{callId:call.callId})).ok,true);
        assert.equal((await emit(caller,'call:end',{callId:call.callId})).ok,true);
        caller.disconnect();callee.disconnect();stranger.disconnect();
    });

    await t.test('group voice calls use real memberships and survive creator leaving',async()=>{
        function emit(socket,event,body) { return new Promise((resolve,reject)=>socket.timeout(2500).emit(event,body,(error,reply)=>error?reject(error):resolve(reply))); }
        async function connect(user) {
            const socket=client(base,{auth:{token:user.token},transports:['websocket'],forceNew:true,reconnection:false}); sockets.push(socket);
            await new Promise((resolve,reject)=>{socket.once('connect',resolve);socket.once('connect_error',reject);});
            await emit(socket,'call:presence',{available:true});return socket;
        }
        const group=await request('/chat/group',users[0].token,{title:'Group voice',memberIds:[users[1].user.id,users[2].user.id]});
        const room=group.body.data.conversationId, peers=await Promise.all(users.slice(0,4).map(connect));
        const call=await emit(peers[0],'groupcall:start',{conversationId:room}); assert.equal(call.ok,true);
        assert.equal((await emit(peers[3],'groupcall:start',{conversationId:room})).code,'FORBIDDEN');
        for(const peer of peers.slice(1,3)) assert.equal((await emit(peer,'groupcall:accept',{callId:call.callId})).ok,true);
        assert.equal((await emit(peers[0],'groupcall:end',{callId:call.callId})).ok,true);
        assert.equal((await emit(peers[1],'groupcall:signal',{callId:call.callId,toUserId:users[2].user.id,data:{type:'offer',sdp:'group-test'}})).ok,true);
        assert.equal((await emit(peers[1],'groupcall:end',{callId:call.callId})).ok,true);
        for(const peer of peers) peer.disconnect();
    });

});
