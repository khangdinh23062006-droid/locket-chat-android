const express=require('express');
const db=require('./config/db'),auth=require('./middlewares/auth.middleware');
const {id,page,asyncRoute:route,fail}=require('./lib/api');
const router=express.Router();router.use(auth);
router.get('/',route(async(req,res)=>{
    const {limit,before}=page(req.query),user=req.user.id;
    const [rows]=await db.query(
        'SELECT n.* FROM user_notifications n JOIN space_members sm ON sm.space_id=n.space_id AND sm.user_id=n.user_id JOIN spaces s ON s.id=n.space_id AND s.archived_at IS NULL WHERE n.user_id=? AND n.id<? ORDER BY n.id DESC LIMIT ?',[user,before,limit+1]);
    const [[counts]]=await db.query('SELECT COUNT(*) AS unread FROM user_notifications n JOIN space_members sm ON sm.space_id=n.space_id AND sm.user_id=n.user_id JOIN spaces s ON s.id=n.space_id AND s.archived_at IS NULL WHERE n.user_id=? AND n.read_at IS NULL',[user]);
    const data=rows.slice(0,limit);res.json({success:true,data,unread:counts.unread,hasMore:rows.length>limit,nextBeforeId:data.at(-1)?.id||null});
}));
router.post('/:id/read',route(async(req,res)=>{
    const [result]=await db.query(
        'UPDATE user_notifications n JOIN space_members sm ON sm.space_id=n.space_id AND sm.user_id=n.user_id JOIN spaces s ON s.id=n.space_id AND s.archived_at IS NULL SET n.read_at=COALESCE(n.read_at,UTC_TIMESTAMP(3)) WHERE n.id=? AND n.user_id=?',[id(req.params.id),req.user.id]);
    if(!result.affectedRows)fail(404,'Notification not found.');
    res.json({success:true});
}));
module.exports=router;
