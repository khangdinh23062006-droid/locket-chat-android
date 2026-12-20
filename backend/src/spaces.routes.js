const express=require('express');
const db=require('./config/db'),auth=require('./middlewares/auth.middleware');
const {id,text,page,like,fail,asyncRoute:route,transaction}=require('./lib/api');
const {access,announce,optionalText}=require('./lib/spaces');
const {wake}=require('./lib/outbox');
const router=express.Router();router.use(auth);
const paged=(res,rows,limit)=>{const data=rows.slice(0,limit);res.json({success:true,data,hasMore:rows.length>limit,nextBeforeId:data.at(-1)?.id||null});};
router.get('/',route(async(req,res)=>{
    const {limit,before}=page(req.query);
    const q=req.query.q===undefined?'':text(req.query.q,100);
    const [rows]=await db.query(
        `SELECT s.*,sm.role FROM spaces s LEFT JOIN space_members sm ON sm.space_id=s.id AND sm.user_id=?
         WHERE s.archived_at IS NULL AND (s.visibility='PUBLIC' OR sm.user_id IS NOT NULL) AND s.id<? AND s.name LIKE ? ESCAPE '=' ORDER BY s.id DESC LIMIT ?`,
        [req.user.id,before,like(q),limit+1]);
    paged(res,rows,limit);
}));
router.get('/search/posts',route(async(req,res)=>{
    const q=text(req.query.q,200),{limit,before}=page(req.query);
    const [rows]=await db.query("SELECT p.*,s.name AS space_name,u.full_name AS author_name FROM space_posts p JOIN spaces s ON s.id=p.space_id AND s.archived_at IS NULL JOIN space_members sm ON sm.space_id=p.space_id AND sm.user_id=? JOIN users u ON u.id=p.author_id WHERE p.deleted_at IS NULL AND p.id<? AND p.body LIKE ? ESCAPE '=' ORDER BY p.id DESC LIMIT ?",[req.user.id,before,like(q),limit+1]);
    paged(res,rows,limit);
}));
router.post('/',route(async(req,res)=>{
    const name=text(req.body?.name,100),description=optionalText(req.body?.description,2000),visibility=req.body?.visibility||'PUBLIC';
    if(!['PUBLIC','PRIVATE'].includes(visibility))fail(400,'Invalid visibility.');
    const space=await transaction(db,async c=>{
        const [result]=await c.query('INSERT INTO spaces(name,description,visibility,owner_id) VALUES (?,?,?,?)',[name,description,visibility,req.user.id]);
        await c.query("INSERT INTO space_members(space_id,user_id,role) VALUES (?,?,'OWNER')",[result.insertId,req.user.id]);return result.insertId;
    });res.status(201).json({success:true,data:{id:space}});
}));
router.get('/:id',route(async(req,res)=>{
    const space=id(req.params.id);
    const [rows]=await db.query("SELECT s.*,sm.role FROM spaces s LEFT JOIN space_members sm ON sm.space_id=s.id AND sm.user_id=? WHERE s.id=? AND s.archived_at IS NULL AND (s.visibility='PUBLIC' OR sm.user_id IS NOT NULL)",[req.user.id,space]);
    if(!rows.length)fail(404,'Space not found.');res.json({success:true,data:rows[0]});
}));
router.patch('/:id',route(async(req,res)=>{
    const space=id(req.params.id);
    await transaction(db,async c=>{
        const existing=await access(c,space,req.user.id,{admin:true,lock:true});
        const name=req.body?.name===undefined?existing.name:text(req.body.name,100);
        const description=req.body?.description===undefined?existing.description:optionalText(req.body.description,2000);
        const visibility=req.body?.visibility===undefined?existing.visibility:req.body.visibility;
        if(!['PUBLIC','PRIVATE'].includes(visibility))fail(400,'Invalid visibility.');
        await c.query('UPDATE spaces SET name=?,description=?,visibility=? WHERE id=?',[name,description,visibility,space]);
    });res.json({success:true});
}));
router.delete('/:id',route(async(req,res)=>{
    await transaction(db,async c=>{
        const space=id(req.params.id),self=await access(c,space,req.user.id,{lock:true});
        if(self.role!=='OWNER')fail(403,'Space owner required.');
        await c.query('UPDATE spaces SET archived_at=UTC_TIMESTAMP(3) WHERE id=?',[space]);
    });res.json({success:true});
}));
router.post('/:id/join',route(async(req,res)=>{
    const space=id(req.params.id);
    const status=await transaction(db,async c=>{
        const [rows]=await c.query('SELECT visibility FROM spaces WHERE id=? AND archived_at IS NULL FOR UPDATE',[space]);
        if(!rows.length)fail(404,'Space not found.');
        const [existing]=await c.query('SELECT 1 FROM space_members WHERE space_id=? AND user_id=?',[space,req.user.id]);
        if(existing.length)return 'JOINED';
        if(rows[0].visibility==='PUBLIC'){
            await c.query("INSERT INTO space_members(space_id,user_id,role) VALUES (?,?,'MEMBER')",[space,req.user.id]);return 'JOINED';
        }
        await c.query("INSERT INTO space_join_requests(space_id,user_id,status) VALUES (?,?,'PENDING') ON DUPLICATE KEY UPDATE status='PENDING',created_at=UTC_TIMESTAMP(3)",[space,req.user.id]);return 'PENDING';
    });res.json({success:true,data:{status}});
}));
router.get('/:id/requests',route(async(req,res)=>{
    const space=id(req.params.id);await access(db,space,req.user.id,{admin:true});
    const [rows]=await db.query("SELECT r.user_id,u.full_name,r.created_at FROM space_join_requests r JOIN users u ON u.id=r.user_id WHERE r.space_id=? AND r.status='PENDING' ORDER BY r.user_id LIMIT 100",[space]);
    res.json({success:true,data:rows});
}));
router.patch('/:id/requests/:userId',route(async(req,res)=>{
    const space=id(req.params.id),user=id(req.params.userId),status=req.body?.status;
    if(!['APPROVED','REJECTED'].includes(status))fail(400,'Invalid decision.');
    await transaction(db,async c=>{
        await access(c,space,req.user.id,{admin:true,lock:true});
        const [requests]=await c.query("SELECT 1 FROM space_join_requests WHERE space_id=? AND user_id=? AND status='PENDING'",[space,user]);
        if(!requests.length)fail(404,'Join request not found.');
        if(status==='APPROVED')await c.query("INSERT INTO space_members(space_id,user_id,role) VALUES (?,?,'MEMBER') ON DUPLICATE KEY UPDATE user_id=user_id",[space,user]);
        await c.query('UPDATE space_join_requests SET status=? WHERE space_id=? AND user_id=?',[status,space,user]);
    });res.json({success:true});
}));
router.get('/:id/members',route(async(req,res)=>{
    const space=id(req.params.id);await access(db,space,req.user.id);
    const [rows]=await db.query('SELECT sm.user_id,sm.role,u.full_name,u.avatar_url FROM space_members sm JOIN users u ON u.id=sm.user_id WHERE sm.space_id=? ORDER BY sm.user_id LIMIT 100',[space]);
    res.json({success:true,data:rows});
}));
router.patch('/:id/members/:userId',route(async(req,res)=>{
    const space=id(req.params.id),user=id(req.params.userId),role=req.body?.role;
    if(!['ADMIN','MEMBER'].includes(role))fail(400,'Invalid role.');
    await transaction(db,async c=>{
        const self=await access(c,space,req.user.id,{lock:true});
        if(self.role!=='OWNER')fail(403,'Space owner required.');
        const [members]=await c.query('SELECT role FROM space_members WHERE space_id=? AND user_id=?',[space,user]);
        if(!members.length)fail(404,'Member not found.');
        if(members[0].role==='OWNER')fail(409,'Transfer ownership before changing this role.');
        await c.query('UPDATE space_members SET role=? WHERE space_id=? AND user_id=?',[role,space,user]);
    });res.json({success:true});
}));
router.patch('/:id/owner',route(async(req,res)=>{
    const space=id(req.params.id),user=id(req.body?.userId);
    await transaction(db,async c=>{
        const self=await access(c,space,req.user.id,{lock:true});
        if(self.role!=='OWNER')fail(403,'Space owner required.');
        const [members]=await c.query('SELECT 1 FROM space_members WHERE space_id=? AND user_id=?',[space,user]);
        if(!members.length)fail(404,'Member not found.');
        await c.query("UPDATE space_members SET role=CASE WHEN user_id=? THEN 'OWNER' WHEN role='OWNER' THEN 'ADMIN' ELSE role END WHERE space_id=?",[user,space]);
        await c.query('UPDATE spaces SET owner_id=? WHERE id=?',[user,space]);
    });res.json({success:true});
}));
router.delete('/:id/members/:userId',route(async(req,res)=>{
    const space=id(req.params.id),user=id(req.params.userId);
    await transaction(db,async c=>{
        const self=await access(c,space,req.user.id,{admin:true,lock:true});
        const [members]=await c.query('SELECT role FROM space_members WHERE space_id=? AND user_id=?',[space,user]);
        if(!members.length)fail(404,'Member not found.');
        if(user===req.user.id||members[0].role==='OWNER'||(members[0].role==='ADMIN'&&self.role!=='OWNER'))fail(403,'Cannot remove this member.');
        await c.query('UPDATE space_tasks SET assignee_id=NULL WHERE space_id=? AND assignee_id=?',[space,user]);
        await c.query('DELETE FROM space_members WHERE space_id=? AND user_id=?',[space,user]);
    });res.json({success:true});
}));
router.post('/:id/leave',route(async(req,res)=>{
    const space=id(req.params.id);
    await transaction(db,async c=>{
        const self=await access(c,space,req.user.id,{lock:true});
        const [others]=await c.query('SELECT user_id FROM space_members WHERE space_id=? AND user_id<>? ORDER BY user_id LIMIT 1',[space,req.user.id]);
        if(self.role==='OWNER'){
            if(others.length){await c.query("UPDATE space_members SET role='OWNER' WHERE space_id=? AND user_id=?",[space,others[0].user_id]);await c.query('UPDATE spaces SET owner_id=? WHERE id=?',[others[0].user_id,space]);}
            else await c.query('UPDATE spaces SET archived_at=UTC_TIMESTAMP(3) WHERE id=?',[space]);
        }
        await c.query('UPDATE space_tasks SET assignee_id=NULL WHERE space_id=? AND assignee_id=?',[space,req.user.id]);
        await c.query('DELETE FROM space_members WHERE space_id=? AND user_id=?',[space,req.user.id]);
    });res.json({success:true});
}));
router.get('/:id/posts',route(async(req,res)=>{
    const space=id(req.params.id),{limit,before}=page(req.query);await access(db,space,req.user.id);
    const q=req.query.q===undefined?'':text(req.query.q,200);
    const [rows]=await db.query("SELECT p.*,u.full_name AS author_name FROM space_posts p JOIN users u ON u.id=p.author_id WHERE p.space_id=? AND p.deleted_at IS NULL AND p.id<? AND p.body LIKE ? ESCAPE '=' ORDER BY p.id DESC LIMIT ?",[space,before,like(q),limit+1]);
    paged(res,rows,limit);
}));
router.post('/:id/posts',route(async(req,res)=>{
    const space=id(req.params.id),body=text(req.body?.body,16000);
    const post=await transaction(db,async c=>{
        await access(c,space,req.user.id,{lock:true});
        const [result]=await c.query('INSERT INTO space_posts(space_id,author_id,body) VALUES (?,?,?)',[space,req.user.id,body]);
        await announce(c,space,req.user.id,'POST',result.insertId);return result.insertId;
    });wake(req);res.status(201).json({success:true,data:{id:post}});
}));
async function postAccess(c,space,post,user,lock=false) {
    const self=await access(c,space,user,{lock});
    const [rows]=await c.query('SELECT * FROM space_posts WHERE id=? AND space_id=? AND deleted_at IS NULL',[post,space]);
    if(!rows.length)fail(404,'Post not found.');
    return {self,post:rows[0]};
}
router.get('/:id/posts/:postId',route(async(req,res)=>{
    const {post}=await postAccess(db,id(req.params.id),id(req.params.postId),req.user.id);res.json({success:true,data:post});
}));
for(const method of ['patch','delete'])router[method]('/:id/posts/:postId',route(async(req,res)=>{
    const space=id(req.params.id),postId=id(req.params.postId);
    await transaction(db,async c=>{
        const {post,self}=await postAccess(c,space,postId,req.user.id,true);
        if(post.author_id!==req.user.id&&!['OWNER','ADMIN'].includes(self.role))fail(403,'Post author or administrator required.');
        if(method==='delete')await c.query('UPDATE space_posts SET deleted_at=UTC_TIMESTAMP(3) WHERE id=?',[postId]);
        else await c.query('UPDATE space_posts SET body=?,edited_at=UTC_TIMESTAMP(3) WHERE id=?',[text(req.body?.body,16000),postId]);
    });res.json({success:true});
}));
router.get('/:id/posts/:postId/comments',route(async(req,res)=>{
    const space=id(req.params.id),post=id(req.params.postId),{limit,before}=page(req.query);await postAccess(db,space,post,req.user.id);
    const [rows]=await db.query('SELECT c.*,u.full_name AS author_name FROM space_comments c JOIN users u ON u.id=c.author_id WHERE c.post_id=? AND c.deleted_at IS NULL AND c.id<? ORDER BY c.id DESC LIMIT ?',[post,before,limit+1]);paged(res,rows,limit);
}));
router.post('/:id/posts/:postId/comments',route(async(req,res)=>{
    const space=id(req.params.id),post=id(req.params.postId),body=text(req.body?.body,4000);
    const comment=await transaction(db,async c=>{
        await postAccess(c,space,post,req.user.id,true);
        const [result]=await c.query('INSERT INTO space_comments(post_id,author_id,body) VALUES (?,?,?)',[post,req.user.id,body]);
        await announce(c,space,req.user.id,'COMMENT',result.insertId);return result.insertId;
    });wake(req);res.status(201).json({success:true,data:{id:comment}});
}));
for(const method of ['patch','delete'])router[method]('/:id/posts/:postId/comments/:commentId',route(async(req,res)=>{
    const space=id(req.params.id),post=id(req.params.postId),comment=id(req.params.commentId);
    await transaction(db,async c=>{
        const {self}=await postAccess(c,space,post,req.user.id,true);
        const [rows]=await c.query('SELECT author_id FROM space_comments WHERE id=? AND post_id=? AND deleted_at IS NULL',[comment,post]);
        if(!rows.length)fail(404,'Comment not found.');
        if(rows[0].author_id!==req.user.id&&!['OWNER','ADMIN'].includes(self.role))fail(403,'Comment author or administrator required.');
        if(method==='delete')await c.query('UPDATE space_comments SET deleted_at=UTC_TIMESTAMP(3) WHERE id=?',[comment]);
        else await c.query('UPDATE space_comments SET body=?,edited_at=UTC_TIMESTAMP(3) WHERE id=?',[text(req.body?.body,4000),comment]);
    });res.json({success:true});
}));
router.use('/:spaceId',require('./space-tools.routes'));
module.exports=router;
