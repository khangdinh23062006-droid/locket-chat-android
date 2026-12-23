const db = require('../config/db');
const { randomUUID } = require('crypto');
module.exports = (io, app) => {
 const calls = new Map();
 async function record(callId,c,reason) {
  if(c.logged)return;
  c.logged=true;
  const seconds=c.answeredAt?Math.max(0,Math.floor((Date.now()-c.answeredAt)/1000)):0;
  const duration=Math.floor(seconds/60)+':'+String(seconds%60).padStart(2,'0');
  const label=c.video?'Cuộc gọi video':'Cuộc gọi thoại';
  const content=label+' · '+(c.answeredAt?'Đã kết thúc · '+duration:reason==='declined'?'Đã từ chối':reason==='timeout'?'Không trả lời':'Đã hủy');
  try {
   const [result]=await db.query(
    "INSERT INTO messages (conversation_id,sender_id,message_type,content,client_message_id) VALUES (?,?,'TEXT',?,?) ON DUPLICATE KEY UPDATE id=LAST_INSERT_ID(id)",
    [c.conversationId,c.owner,content,callId]);
   await db.query('UPDATE conversations SET updated_at=NOW() WHERE id=?',[c.conversationId]);
   const [rows]=await db.query('SELECT m.*,u.full_name AS sender_name,u.avatar_url AS sender_avatar FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.id=?',[result.insertId]);
   if(rows.length)for(const userId of c.recipients){
    io.to('user_'+userId).emit('new_message',rows[0]);
    io.to('user_'+userId).emit('conversation_changed');
   }
  } catch(e){console.error('Call history save failed:',e.code||e.message);}
 }
 io.on('connection', socket => {
  const fail = ack => typeof ack === 'function' && ack({error:'Không thể thực hiện cuộc gọi'});
  socket.on('call:start', async (data, ack) => {
   try {
    if(!data || !Number.isSafeInteger(Number(data.conversationId)))return fail(ack);
    const id = Number(data.conversationId);
    const [members] = await db.query('SELECT cm.user_id,c.type,u.full_name,u.avatar_url FROM conversation_members cm JOIN conversations c ON c.id=cm.conversation_id JOIN users u ON u.id=cm.user_id WHERE cm.conversation_id=?',[id]);
    if (members.length<2 || !members.some(m=>m.user_id===socket.userId)) return fail(ack);
    if ([...calls.values()].some(c=>c.owner===socket.userId || c.members.has(socket.userId))) return fail(ack);
    const callId=randomUUID(), invited=new Set(members.map(m=>m.user_id));
    const call={profiles:members.map(m=>({id:m.user_id,name:m.full_name||"",avatar:m.avatar_url||""})),conversationId:id,recipients:[...invited],invited,members:new Map(),video:!!data.video,group:members[0].type==="GROUP",owner:socket.userId};
    if (app.locals.pushCall) app.locals.pushCall([...invited].filter(x=>x!==socket.userId),
      {type:'call',callId,video:String(call.video),expires:String(Date.now()+60000)}).catch(e=>console.warn('Call push unavailable'));
    calls.set(callId,call);
    call.timer=setTimeout(()=>{ if(calls.get(callId)===call && call.members.size<2) {
     for(const userId of invited) io.to('user_'+userId).emit('call:ended',{callId});
     calls.delete(callId); record(callId,call,"timeout");
    } },60000);
    for(const userId of invited) if(userId!==socket.userId)
     io.to('user_'+userId).emit('call:incoming',{callId,video:call.video});
    if(typeof ack==='function') ack({callId,video:call.video});
   } catch(e) { fail(ack); }
  });
  socket.on('call:decline',(data,ack)=>{
   if(!data || typeof data.callId!=='string')return;
   const c=calls.get(data.callId);
   if(c && c.invited.has(socket.userId) && !c.members.has(socket.userId)) {
    c.invited.delete(socket.userId);
    if(c.invited.size<2) {
     clearTimeout(c.timer);calls.delete(data.callId);record(data.callId,c,"declined");
     for(const userId of c.invited) io.to('user_'+userId).emit('call:ended',{callId:data.callId});
    }
   }
   if(typeof ack==='function')ack({ok:true});
  });
  socket.on('call:join',(data,ack)=>{
   if(!data || typeof data.callId!=='string')return;
   const c=calls.get(data.callId);
   if(!c || !c.invited.has(socket.userId) || c.members.size>=6 ||
      [...calls.entries()].some(([id,x])=>id!==data.callId && x.members.has(socket.userId))) return fail(ack);
   if(c.members.has(socket.userId)) return fail(ack);
   const peers=[...c.members.keys()];
   c.members.set(socket.userId,socket.id);
   socket.join('call_'+data.callId);
   if(c.members.size>=2) { clearTimeout(c.timer); if(!c.answeredAt)c.answeredAt=Date.now(); }
      const iceServers=[{urls:'stun:stun.l.google.com:19302'}];
   if(process.env.TURN_URLS && process.env.TURN_USERNAME && process.env.TURN_PASSWORD)
    iceServers.push({urls:process.env.TURN_URLS.split(',').map(x=>x.trim()).filter(Boolean),
     username:process.env.TURN_USERNAME,credential:process.env.TURN_PASSWORD});
   if(typeof ack==='function') ack({peers,profiles:c.profiles,video:c.video,iceServers,relayOnly:process.env.TURN_RELAY_ONLY==='true'});
  });
  socket.on('call:signal',data=>{
   if(!data || typeof data.callId!=='string')return;
   const c=calls.get(data.callId);
   if(!c || c.members.get(socket.userId)!==socket.id || !c.members.has(Number(data.to))) return;
   if(JSON.stringify(data.payload||{}).length>100000) return;
   io.to(c.members.get(Number(data.to))).emit('call:signal',{from:socket.userId,payload:data.payload});
  });
  const leave=callId=>{
   const c=calls.get(callId);
   if(!c) return;
   if(c.owner===socket.userId && c.members.size===0){
    clearTimeout(c.timer);calls.delete(callId);record(callId,c,"cancelled");
    for(const userId of c.invited)io.to('user_'+userId).emit('call:ended',{callId});
    if(app.locals.pushCall)app.locals.pushCall([...c.invited],{type:'call_end',callId}).catch(()=>{});
    return;
   }
   if(c.members.get(socket.userId)!==socket.id) return;
   c.members.delete(socket.userId); socket.leave('call_'+callId);
   io.to('call_'+callId).emit('call:left',{userId:socket.userId});
   if(!c.group || c.members.size===0) {
    clearTimeout(c.timer); calls.delete(callId);record(callId,c,"ended");
    if(app.locals.pushCall)app.locals.pushCall([...c.invited],{type:'call_end',callId}).catch(()=>{});
    for(const userId of c.invited) io.to('user_'+userId).emit('call:ended',{callId});
   }
  };
  socket.on('call:leave',data=>leave(data.callId));
  socket.on('disconnect',()=>{ for(const [id] of calls) leave(id); });
 });
};
