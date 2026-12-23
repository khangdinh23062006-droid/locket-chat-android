const db=require('../config/db');
const allowed=['forest','ocean','lavender','rose','amber','slate'];
exports.get=async(req,res)=>{
 try{const [r]=await db.query('SELECT c.theme_key FROM conversations c JOIN conversation_members m ON m.conversation_id=c.id WHERE c.id=? AND m.user_id=?',[req.params.conversationId,req.user.id]);
 if(!r.length)return res.sendStatus(403);return res.json({success:true,data:{theme:r[0].theme_key||'forest'}});
 }catch(e){res.sendStatus(500);}
};
exports.set=async(req,res)=>{
 const theme=req.body.theme;if(!allowed.includes(theme))return res.sendStatus(400);
 try{
 await db.query('UPDATE conversations c JOIN conversation_members m ON m.conversation_id=c.id SET c.theme_key=? WHERE c.id=? AND m.user_id=?',[theme,req.params.conversationId,req.user.id]);
 const [members]=await db.query('SELECT user_id FROM conversation_members WHERE conversation_id=?',[req.params.conversationId]);
 if(!members.some(m=>Number(m.user_id)===Number(req.user.id)))return res.sendStatus(403);
 const io=req.app.get('io');if(io)for(const m of members)io.to('user_'+m.user_id).emit('chat:theme',{conversationId:Number(req.params.conversationId),theme});
 res.json({success:true,data:{theme}});
 }catch(e){res.sendStatus(500);}
};
