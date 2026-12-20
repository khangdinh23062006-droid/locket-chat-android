const express=require('express');
const path=require('node:path');
const fs=require('node:fs/promises');
const db=require('./config/db');
const upload=require('./middlewares/upload.middleware');
const {id,text,page,fail,asyncRoute:route,transaction}=require('./lib/api');
const {access,announce,optionalText,date}=require('./lib/spaces');
const {wake}=require('./lib/outbox');
const router=express.Router({mergeParams:true});
const result=(res,rows,limit)=>{const data=rows.slice(0,limit);res.json({success:true,data,hasMore:rows.length>limit,nextBeforeId:data.at(-1)?.id||null});};
const space=req=>id(req.params.spaceId);
const mayManage=(self,creator,user)=>{if(creator!==user&&!['OWNER','ADMIN'].includes(self.role))fail(403,'Author or administrator required.');};

router.get('/documents',route(async(req,res)=>{
    const sid=space(req),{limit,before}=page(req.query);await access(db,sid,req.user.id);
    const [rows]=await db.query("SELECT id,space_id,uploader_id,file_name,file_size,mime_type,created_at,CONCAT('/api/spaces/',space_id,'/documents/',id,'/file') AS file_url FROM space_documents WHERE space_id=? AND id<? ORDER BY id DESC LIMIT ?",[sid,before,limit+1]);result(res,rows,limit);
}));
router.post('/documents',(req,res,next)=>access(db,space(req),req.user.id).then(()=>next(),next),upload.single('file'),route(async(req,res)=>{
    let keep=false;
    try {
        if(!req.file||req.file.originalname.length>255)fail(400,'Document is required.');
        const sid=space(req);
        const document=await transaction(db,async c=>{
            await access(c,sid,req.user.id,{lock:true});
            const [created]=await c.query('INSERT INTO space_documents(space_id,uploader_id,storage_name,file_name,file_size,mime_type) VALUES (?,?,?,?,?,?)',[sid,req.user.id,req.file.filename,req.file.originalname,req.file.size,req.file.mimetype]);
            await announce(c,sid,req.user.id,'DOCUMENT',created.insertId);return created.insertId;
        });
        keep=true;wake(req);res.status(201).json({success:true,data:{id:document,file_url:'/api/spaces/'+sid+'/documents/'+document+'/file'}});
    }finally{if(req.file&&!keep)await fs.unlink(req.file.path).catch(()=>{});}
}));
router.get('/documents/:id/file',route(async(req,res)=>{
    const sid=space(req);await access(db,sid,req.user.id);
    const [rows]=await db.query('SELECT storage_name,file_name FROM space_documents WHERE id=? AND space_id=?',[id(req.params.id),sid]);
    if(!rows.length)fail(404,'Document not found.');
    const item=rows[0];
    if(path.basename(item.storage_name)!==item.storage_name)fail(404,'Document not found.');
    res.set('Cache-Control','private, no-store');res.set('X-Content-Type-Options','nosniff');
    res.download(path.join(upload.directory,item.storage_name),item.file_name,error=>{if(error&&!res.headersSent)res.sendStatus(error.statusCode===404?404:500);});
}));
router.delete('/documents/:id',route(async(req,res)=>{
    const sid=space(req);
    const name=await transaction(db,async c=>{
        const self=await access(c,sid,req.user.id,{lock:true});
        const [rows]=await c.query('SELECT uploader_id,storage_name FROM space_documents WHERE id=? AND space_id=?',[id(req.params.id),sid]);
        if(!rows.length)fail(404,'Document not found.');mayManage(self,rows[0].uploader_id,req.user.id);
        await c.query('DELETE FROM space_documents WHERE id=?',[id(req.params.id)]);return rows[0].storage_name;
    });
    if(path.basename(name)===name)await fs.unlink(path.join(upload.directory,name)).catch(()=>{});
    res.json({success:true});
}));

router.get('/events',route(async(req,res)=>{
    const sid=space(req),{limit,before}=page(req.query);await access(db,sid,req.user.id);
    const [rows]=await db.query('SELECT * FROM space_events WHERE space_id=? AND id<? ORDER BY id DESC LIMIT ?',[sid,before,limit+1]);result(res,rows,limit);
}));
router.post('/events',route(async(req,res)=>{
    const sid=space(req),title=text(req.body?.title,100),place=optionalText(req.body?.place,200),start=date(req.body?.startsAt),end=date(req.body?.endsAt);
    if(end<=start||start.getTime()<=Date.now())fail(400,'Event must start in the future and end after it starts.');
    const event=await transaction(db,async c=>{
        await access(c,sid,req.user.id,{lock:true});
        const [created]=await c.query('INSERT INTO space_events(space_id,creator_id,title,place,starts_at,ends_at) VALUES (?,?,?,?,?,?)',[sid,req.user.id,title,place,start,end]);
        await announce(c,sid,req.user.id,'EVENT',created.insertId);return created.insertId;
    });wake(req);res.status(201).json({success:true,data:{id:event}});
}));
for(const method of ['patch','delete'])router[method]('/events/:id',route(async(req,res)=>{
    const sid=space(req),event=id(req.params.id);
    await transaction(db,async c=>{
        const self=await access(c,sid,req.user.id,{lock:true});
        const [rows]=await c.query('SELECT * FROM space_events WHERE id=? AND space_id=?',[event,sid]);
        if(!rows.length)fail(404,'Event not found.');mayManage(self,rows[0].creator_id,req.user.id);
        if(method==='delete')await c.query('DELETE FROM space_events WHERE id=?',[event]);
        else {
            const old=rows[0],start=req.body?.startsAt===undefined?old.starts_at:date(req.body.startsAt),end=req.body?.endsAt===undefined?old.ends_at:date(req.body.endsAt);
            if(end<=start)fail(400,'End must follow start.');
            await c.query('UPDATE space_events SET title=?,place=?,starts_at=?,ends_at=? WHERE id=?',[req.body?.title===undefined?old.title:text(req.body.title,100),req.body?.place===undefined?old.place:optionalText(req.body.place,200),start,end,event]);
        }
    });res.json({success:true});
}));

router.get('/polls',route(async(req,res)=>{
    const sid=space(req),{limit,before}=page(req.query);await access(db,sid,req.user.id);
    const [rows]=await db.query('SELECT * FROM space_polls WHERE space_id=? AND id<? ORDER BY id DESC LIMIT ?',[sid,before,limit+1]);result(res,rows,limit);
}));
router.post('/polls',route(async(req,res)=>{
    const sid=space(req),question=text(req.body?.question,500),options=req.body?.options,end=date(req.body?.endsAt,true);
    if(!Array.isArray(options)||options.length<2||options.length>10)fail(400,'Provide 2 to 10 poll options.');
    const labels=options.map(option=>text(option,200));if(new Set(labels).size!==labels.length)fail(400,'Poll options must differ.');
    if(end&&end.getTime()<=Date.now())fail(400,'Poll deadline must be in the future.');
    const poll=await transaction(db,async c=>{
        await access(c,sid,req.user.id,{lock:true});
        const [created]=await c.query('INSERT INTO space_polls(space_id,creator_id,question,ends_at) VALUES (?,?,?,?)',[sid,req.user.id,question,end]);
        for(const label of labels)await c.query('INSERT INTO space_poll_options(poll_id,label) VALUES (?,?)',[created.insertId,label]);
        await announce(c,sid,req.user.id,'POLL',created.insertId);return created.insertId;
    });wake(req);res.status(201).json({success:true,data:{id:poll}});
}));
router.get('/polls/:id',route(async(req,res)=>{
    const sid=space(req),poll=id(req.params.id);await access(db,sid,req.user.id);
    const [rows]=await db.query('SELECT * FROM space_polls WHERE id=? AND space_id=?',[poll,sid]);if(!rows.length)fail(404,'Poll not found.');
    const [options]=await db.query('SELECT o.id,o.label,COUNT(v.user_id) AS votes FROM space_poll_options o LEFT JOIN space_poll_votes v ON v.option_id=o.id WHERE o.poll_id=? GROUP BY o.id,o.label ORDER BY o.id',[poll]);
    const [mine]=await db.query('SELECT option_id FROM space_poll_votes WHERE poll_id=? AND user_id=?',[poll,req.user.id]);
    res.json({success:true,data:{...rows[0],options,myOptionId:mine[0]?.option_id||null}});
}));
router.put('/polls/:id/vote',route(async(req,res)=>{
    const sid=space(req),poll=id(req.params.id),option=id(req.body?.optionId);
    await transaction(db,async c=>{
        await access(c,sid,req.user.id,{lock:true});
        const [rows]=await c.query('SELECT * FROM space_polls WHERE id=? AND space_id=? FOR UPDATE',[poll,sid]);
        if(!rows.length)fail(404,'Poll not found.');
        if(rows[0].closed_at||(rows[0].ends_at&&rows[0].ends_at.getTime()<=Date.now()))fail(409,'Poll is closed.');
        const [allowed]=await c.query('SELECT 1 FROM space_poll_options WHERE id=? AND poll_id=?',[option,poll]);if(!allowed.length)fail(400,'Option does not belong to this poll.');
        await c.query('INSERT INTO space_poll_votes(poll_id,user_id,option_id) VALUES (?,?,?) ON DUPLICATE KEY UPDATE option_id=VALUES(option_id)',[poll,req.user.id,option]);
    });res.json({success:true});
}));
router.post('/polls/:id/close',route(async(req,res)=>{
    const sid=space(req),poll=id(req.params.id);
    await transaction(db,async c=>{
        const self=await access(c,sid,req.user.id,{lock:true});
        const [rows]=await c.query('SELECT creator_id FROM space_polls WHERE id=? AND space_id=?',[poll,sid]);if(!rows.length)fail(404,'Poll not found.');
        mayManage(self,rows[0].creator_id,req.user.id);
        await c.query('UPDATE space_polls SET closed_at=COALESCE(closed_at,UTC_TIMESTAMP(3)) WHERE id=?',[poll]);
    });res.json({success:true});
}));
router.delete('/polls/:id',route(async(req,res)=>{
    const sid=space(req),poll=id(req.params.id);
    await transaction(db,async c=>{
        const self=await access(c,sid,req.user.id,{lock:true});
        const [rows]=await c.query('SELECT creator_id FROM space_polls WHERE id=? AND space_id=?',[poll,sid]);
        if(!rows.length)fail(404,'Poll not found.');mayManage(self,rows[0].creator_id,req.user.id);
        await c.query('DELETE FROM space_polls WHERE id=?',[poll]);
    });res.json({success:true});
}));

router.get('/tasks',route(async(req,res)=>{
    const sid=space(req),{limit,before}=page(req.query);await access(db,sid,req.user.id);
    const [rows]=await db.query('SELECT * FROM space_tasks WHERE space_id=? AND id<? ORDER BY id DESC LIMIT ?',[sid,before,limit+1]);result(res,rows,limit);
}));
router.post('/tasks',route(async(req,res)=>{
    const sid=space(req),title=text(req.body?.title,100),description=optionalText(req.body?.description,2000),assignee=req.body?.assigneeId==null?null:id(req.body.assigneeId),due=date(req.body?.dueAt,true);
    const task=await transaction(db,async c=>{
        await access(c,sid,req.user.id,{lock:true});
        if(assignee){const [member]=await c.query('SELECT 1 FROM space_members WHERE space_id=? AND user_id=?',[sid,assignee]);if(!member.length)fail(400,'Assignee must be a space member.');}
        const [created]=await c.query('INSERT INTO space_tasks(space_id,creator_id,assignee_id,title,description,due_at) VALUES (?,?,?,?,?,?)',[sid,req.user.id,assignee,title,description,due]);
        await announce(c,sid,req.user.id,'TASK',created.insertId);return created.insertId;
    });wake(req);res.status(201).json({success:true,data:{id:task}});
}));
router.patch('/tasks/:id',route(async(req,res)=>{
    const sid=space(req),task=id(req.params.id),body=req.body||{};
    const allowed=['title','description','assigneeId','dueAt','status'];
    if(Object.keys(body).some(key=>!allowed.includes(key)))fail(400,'Unknown task field.');
    await transaction(db,async c=>{
        const self=await access(c,sid,req.user.id,{lock:true});
        const [rows]=await c.query('SELECT * FROM space_tasks WHERE id=? AND space_id=?',[task,sid]);if(!rows.length)fail(404,'Task not found.');
        const old=rows[0],manager=old.creator_id===req.user.id||['OWNER','ADMIN'].includes(self.role);
        if(!manager&&(old.assignee_id!==req.user.id||Object.keys(body).some(key=>key!=='status')))fail(403,'Only the assignee can change status; other edits require the creator or administrator.');
        const assignee=body.assigneeId===undefined?old.assignee_id:body.assigneeId===null?null:id(body.assigneeId);
        if(assignee){const [member]=await c.query('SELECT 1 FROM space_members WHERE space_id=? AND user_id=?',[sid,assignee]);if(!member.length)fail(400,'Assignee must be a space member.');}
        const status=body.status===undefined?old.status:body.status;if(!['TODO','IN_PROGRESS','DONE'].includes(status))fail(400,'Invalid task status.');
        await c.query('UPDATE space_tasks SET title=?,description=?,assignee_id=?,due_at=?,status=? WHERE id=?',[body.title===undefined?old.title:text(body.title,100),body.description===undefined?old.description:optionalText(body.description,2000),assignee,body.dueAt===undefined?old.due_at:date(body.dueAt,true),status,task]);
    });res.json({success:true});
}));
router.delete('/tasks/:id',route(async(req,res)=>{
    const sid=space(req),task=id(req.params.id);
    await transaction(db,async c=>{
        const self=await access(c,sid,req.user.id,{lock:true});
        const [rows]=await c.query('SELECT creator_id FROM space_tasks WHERE id=? AND space_id=?',[task,sid]);if(!rows.length)fail(404,'Task not found.');mayManage(self,rows[0].creator_id,req.user.id);
        await c.query('DELETE FROM space_tasks WHERE id=?',[task]);
    });res.json({success:true});
}));
module.exports=router;
