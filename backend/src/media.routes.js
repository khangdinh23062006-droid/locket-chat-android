const express=require('express');
const path=require('node:path');
const db=require('./config/db');
const auth=require('./middlewares/auth.middleware');
const upload=require('./middlewares/upload.middleware');
const {asyncRoute}=require('./lib/api');
const router=express.Router();
router.get('/:filename',auth,asyncRoute(async(req,res)=>{
    const name=req.params.filename;
    if(!/^[a-zA-Z0-9_.-]{1,255}$/.test(name)||name==='.'||name==='..')return res.sendStatus(404);
    const url='/uploads/'+name,user=req.user.id;
    const [allowed]=await db.query(
        `SELECT 1 FROM messages m JOIN conversation_members cm ON cm.conversation_id=m.conversation_id
         WHERE m.file_url=? AND m.message_type IN ('IMAGE','VIDEO','AUDIO','FILE') AND m.deleted_at IS NULL AND cm.user_id=?
         UNION ALL
         SELECT 1 FROM locket_moments lm WHERE lm.image_url=? AND
          (lm.sender_id=? OR EXISTS(SELECT 1 FROM friendships f WHERE f.user_id=? AND f.friend_id=lm.sender_id AND f.status='ACCEPTED'))
         UNION ALL SELECT 1 FROM users WHERE avatar_url=? LIMIT 1`,[url,user,url,user,user,url]);
    if(!allowed.length)return res.sendStatus(404);
    res.set('Cache-Control','private, no-store');
    res.set('X-Content-Type-Options','nosniff');
    res.sendFile(path.join(upload.directory,name),error=>{if(error&&!res.headersSent)res.sendStatus(error.statusCode===404?404:500);});
}));
module.exports=router;
