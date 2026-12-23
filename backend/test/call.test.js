const {test}=require('node:test');
const assert=require('node:assert/strict');
const vm=require('node:vm'),fs=require('node:fs');
function setup(direct=false){
 const sockets=[],deliveries=[],saved=[];let connection;
 const io={on:(event,fn)=>connection=fn,to:room=>({emit:(event,data)=>deliveries.push({room,event,data})})};
 const db={query:async(sql,args)=>{
 if(sql.startsWith('INSERT INTO messages')){saved.push(args);return [{insertId:42}];}
 if(sql.startsWith('UPDATE conversations'))return [{}];
 if(sql.startsWith('SELECT m.*'))return [[{id:42,content:saved.at(-1)?.[2]}]];
 return [direct?[{user_id:1,type:'DIRECT'},{user_id:2,type:'DIRECT'}]:[{user_id:1,type:"GROUP"},{user_id:2,type:"GROUP"},{user_id:3,type:"GROUP"}]];}};
 const context={module:{exports:{}},require:name=>name==='../config/db'?db:require(name),
 process:{env:{}},setTimeout:()=>0,clearTimeout(){},console};
 vm.runInNewContext(fs.readFileSync(__dirname+'/../src/sockets/call.socket.js','utf8'),context);
 context.module.exports(io,{locals:{}});
 function socket(id){const handlers={};const s={id:'s'+id,userId:id,on:(e,f)=>handlers[e]=f,join(){},leave(){},handlers};connection(s);sockets.push(s);return s;}
 return {socket,deliveries,saved};
}
test('non-member cannot start a call',async()=>{
 const {socket}=setup();let result;
 await socket(9).handlers['call:start']({conversationId:1},r=>result=r);
 assert.ok(result.error);
});
test('members join and signaling reaches only joined target',async()=>{
 const {socket,deliveries}=setup();const a=socket(1),b=socket(2),outsider=socket(9);let call;
 await a.handlers['call:start']({conversationId:1,video:true},r=>call=r);
 a.handlers['call:join'](call,()=>{});
 let rejected;outsider.handlers['call:join'](call,r=>rejected=r);assert.ok(rejected.error);
 b.handlers['call:join'](call,r=>assert.deepEqual(Array.from(r.peers),[1]));
 const count=deliveries.length;
 outsider.handlers['call:signal']({...call,to:1,payload:{description:'invalid'}});
 assert.equal(deliveries.length,count);
 a.handlers['call:signal']({...call,to:2,payload:{candidate:{candidate:'test'}}});
 assert.equal(deliveries.at(-1).room,'s2');
});
test('declining a direct invitation ends it',async()=>{
 const {socket,deliveries}=setup();const a=socket(1),b=socket(2),c=socket(3);let call;
 await a.handlers['call:start']({conversationId:1},r=>call=r);
 a.handlers['call:join'](call,()=>{});
 b.handlers['call:decline'](call,()=>{});c.handlers['call:decline'](call,()=>{});
 assert.equal(deliveries.at(-1).event,'call:ended');
});

test('group departure leaves remaining participants connected',async()=>{
 const {socket,deliveries}=setup();const a=socket(1),b=socket(2);let call;
 await a.handlers['call:start']({conversationId:1},r=>call=r);
 a.handlers['call:join'](call,()=>{});b.handlers['call:join'](call,()=>{});
 a.handlers['call:leave'](call);
 assert.equal(deliveries.at(-1).event,'call:left');
});
test('direct call ends for both when one participant leaves',async()=>{
 const {socket,deliveries}=setup(true);const a=socket(1),b=socket(2);let call;
 await a.handlers['call:start']({conversationId:1},r=>call=r);
 a.handlers['call:join'](call,()=>{});b.handlers['call:join'](call,()=>{});
 a.handlers['call:leave'](call);
 assert.ok(deliveries.some(d=>d.room==='user_2'&&d.event==='call:ended'));
 let result;b.handlers['call:join'](call,r=>result=r);assert.ok(result.error);
});
test('ended call persists one chat message and notifies recipients',async()=>{
 const {socket,deliveries,saved}=setup(true);const a=socket(1),b=socket(2);let call;
 await a.handlers['call:start']({conversationId:1,video:true},r=>call=r);
 a.handlers['call:join'](call,()=>{});b.handlers['call:join'](call,()=>{});
 a.handlers['call:leave'](call);b.handlers['call:leave'](call);
 await new Promise(resolve=>setImmediate(resolve));
 assert.equal(saved.length,1);
 assert.match(saved[0][2],/Cuộc gọi video.*Đã kết thúc/);
 assert.ok(deliveries.some(d=>d.room==='user_2'&&d.event==='new_message'));
});
test('declined call records its status in chat',async()=>{
 const {socket,saved}=setup(true);const a=socket(1),b=socket(2);let call;
 await a.handlers['call:start']({conversationId:1},r=>call=r);
 a.handlers['call:join'](call,()=>{});b.handlers['call:decline'](call,()=>{});
 await new Promise(resolve=>setImmediate(resolve));
 assert.equal(saved.length,1);assert.match(saved[0][2],/Đã từ chối/);
});