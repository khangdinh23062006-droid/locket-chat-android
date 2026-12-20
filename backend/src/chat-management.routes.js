const express=require('express');
const db=require('./config/db');
const auth=require('./middlewares/auth.middleware');
const {id,text,page,like,fail,asyncRoute:route,transaction}=require('./lib/api');
const {enqueue,wake}=require('./lib/outbox');
const {randomUUID}=require('node:crypto');
const router=express.Router();router.use(auth);

async function group(connection,room,user,admin=false) {
    const [rooms]=await connection.query("SELECT id,type FROM conversations WHERE id=? FOR UPDATE",[room]);
    if(!rooms.length||rooms[0].type!=='GROUP')fail(404,'Group not found.');
    const [members]=await connection.query('SELECT user_id,role FROM conversation_members WHERE conversation_id=? ORDER BY user_id',[room]);
    const self=members.find(member=>member.user_id===user);
    if(!self)fail(404,'Group not found.');
    if(admin&&self.role!=='ADMIN')fail(403,'Group administrator required.');
    return {members,self};
}
async function changed(connection,room,members) {
    await connection.query('UPDATE conversations SET updated_at=NOW() WHERE id=?',[room]);
    await enqueue(connection,'conversation',room,'conversation:'+randomUUID(),{members:members.map(m=>m.user_id)});
}
router.get('/conversations/:id/members',route(async(req,res)=>{
    const room=id(req.params.id);
    const [membership]=await db.query('SELECT 1 FROM conversation_members WHERE conversation_id=? AND user_id=?',[room,req.user.id]);
    if(!membership.length)fail(404,'Conversation not found.');
    const [members]=await db.query('SELECT cm.user_id,cm.role,u.full_name,u.avatar_url FROM conversation_members cm JOIN users u ON u.id=cm.user_id WHERE cm.conversation_id=? ORDER BY cm.user_id',[room]);
    res.json({success:true,data:members});
}));
router.patch('/conversations/:id',route(async(req,res)=>{
    const room=id(req.params.id),title=text(req.body?.title,100);
    await transaction(db,async c=>{
        const {members}=await group(c,room,req.user.id,true);
        await c.query('UPDATE conversations SET title=? WHERE id=?',[title,room]);await changed(c,room,members);
    });wake(req);res.json({success:true});
}));
router.post('/conversations/:id/members',route(async(req,res)=>{
    const room=id(req.params.id);
    if(!Array.isArray(req.body?.memberIds)||!req.body.memberIds.length||req.body.memberIds.length>100)fail(400,'Select members.');
    const added=[...new Set(req.body.memberIds.map(id))];
    await transaction(db,async c=>{
        const {members}=await group(c,room,req.user.id,true);
        const fresh=added.filter(user=>!members.some(m=>m.user_id===user));
        if(members.length+fresh.length>101)fail(400,'Group member limit exceeded.');
        if(fresh.length){
            const [friends]=await c.query("SELECT friend_id FROM friendships WHERE user_id=? AND friend_id IN (?) AND status='ACCEPTED'",[req.user.id,fresh]);
            if(friends.length!==fresh.length)fail(400,'All added users must be accepted friends.');
            for(const user of fresh)await c.query("INSERT INTO conversation_members(conversation_id,user_id,role) VALUES (?,?,'MEMBER')",[room,user]);
        }
        await changed(c,room,[...members,...fresh.map(user_id=>({user_id}))]);
    });wake(req);res.json({success:true});
}));
router.delete('/conversations/:id/members/:userId',route(async(req,res)=>{
    const room=id(req.params.id),target=id(req.params.userId);
    if(target===req.user.id)fail(400,'Use the leave endpoint for your own membership.');
    await transaction(db,async c=>{
        const {members}=await group(c,room,req.user.id,true);
        const selected=members.find(m=>m.user_id===target);
        if(!selected)fail(404,'Member not found.');
        if(selected.role==='ADMIN')fail(403,'Transfer or demote the administrator first.');
        await c.query('DELETE FROM conversation_members WHERE conversation_id=? AND user_id=?',[room,target]);await changed(c,room,members);
    });wake(req);res.json({success:true});
}));
router.patch('/conversations/:id/members/:userId',route(async(req,res)=>{
    const room=id(req.params.id),target=id(req.params.userId),role=req.body?.role;
    if(!['ADMIN','MEMBER'].includes(role))fail(400,'Invalid member role.');
    await transaction(db,async c=>{
        const {members}=await group(c,room,req.user.id,true);
        if(!members.some(m=>m.user_id===target))fail(404,'Member not found.');
        if(role==='MEMBER'&&members.filter(m=>m.role==='ADMIN'&&m.user_id!==target).length===0)fail(409,'The group must retain an administrator.');
        await c.query('UPDATE conversation_members SET role=? WHERE conversation_id=? AND user_id=?',[role,room,target]);await changed(c,room,members);
    });wake(req);res.json({success:true});
}));
router.post('/conversations/:id/leave',route(async(req,res)=>{
    const room=id(req.params.id);
    await transaction(db,async c=>{
        const {members,self}=await group(c,room,req.user.id);
        const remaining=members.filter(m=>m.user_id!==req.user.id);
        if(self.role==='ADMIN'&&remaining.length&&!remaining.some(m=>m.role==='ADMIN')){
            await c.query("UPDATE conversation_members SET role='ADMIN' WHERE conversation_id=? AND user_id=?",[room,remaining[0].user_id]);
        }
        await c.query('DELETE FROM conversation_members WHERE conversation_id=? AND user_id=?',[room,req.user.id]);
        await changed(c,room,members);
        if(!remaining.length)await c.query('DELETE FROM conversations WHERE id=?',[room]);
    });wake(req);res.json({success:true});
}));
router.get('/conversations/:id/messages/search',route(async(req,res)=>{
    const room=id(req.params.id),q=text(req.query.q,200),{limit,before}=page(req.query);
    const [member]=await db.query('SELECT 1 FROM conversation_members WHERE conversation_id=? AND user_id=?',[room,req.user.id]);
    if(!member.length)fail(404,'Conversation not found.');
    const [rows]=await db.query("SELECT m.*,u.full_name AS sender_name FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.conversation_id=? AND m.deleted_at IS NULL AND m.id<? AND m.content LIKE ? ESCAPE '=' ORDER BY m.id DESC LIMIT ?",[room,before,like(q),limit+1]);
    const data=rows.slice(0,limit);res.json({success:true,data,hasMore:rows.length>limit,nextBeforeId:data.at(-1)?.id||null});
}));
async function mutateMessage(req,remove) {
    const messageId=id(req.params.id);
    return transaction(db,async c=>{
        const [rows]=await c.query('SELECT m.* FROM messages m JOIN conversation_members cm ON cm.conversation_id=m.conversation_id AND cm.user_id=? WHERE m.id=? FOR UPDATE',[req.user.id,messageId]);
        if(!rows.length)fail(404,'Message not found.');
        const m=rows[0];
        if(m.sender_id!==req.user.id)fail(403,'Only the sender can change this message.');
        if(m.deleted_at){if(remove)return m;fail(409,'Message has been recalled.');}
        if(remove)await c.query("UPDATE messages SET content='Tin nhắn đã thu hồi',message_type='TEXT',file_url=NULL,file_name=NULL,file_size=NULL,deleted_at=UTC_TIMESTAMP(3) WHERE id=?",[messageId]);
        else {
            if(m.message_type!=='TEXT')fail(400,'Only text messages can be edited.');
            const content=text(req.body?.content,16000);
            await c.query('UPDATE messages SET content=?,edited_at=UTC_TIMESTAMP(3) WHERE id=?',[content,messageId]);
        }
        const [updated]=await c.query('SELECT m.*,u.full_name AS sender_name,u.avatar_url AS sender_avatar FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.id=?',[messageId]);
        await enqueue(c,'chat_updated',messageId,'message_update:'+randomUUID());return updated[0];
    });
}
router.patch('/messages/:id',route(async(req,res)=>{const data=await mutateMessage(req,false);wake(req);res.json({success:true,data});}));
router.delete('/messages/:id',route(async(req,res)=>{const data=await mutateMessage(req,true);wake(req);res.json({success:true,data});}));
module.exports=router;
