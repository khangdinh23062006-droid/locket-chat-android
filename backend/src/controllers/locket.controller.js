const db=require('../config/db');
const {transaction,fail,id,text}=require('../lib/api');
const {enqueue,wake}=require('../lib/outbox');
exports.sendMoment=async(req,res)=>{
    let keep=false;
    try{
        if(!req.file||!req.file.mimetype.startsWith('image/'))fail(400,'Image file is required.');
        const caption=req.body?.caption===undefined?'':String(req.body.caption);
        if(caption.length>255)fail(400,'Caption is too long.');
        const data=await transaction(db,async c=>{
            const [result]=await c.query('INSERT INTO locket_moments(sender_id,image_url,caption) VALUES (?,?,?)',[req.user.id,'/uploads/'+req.file.filename,caption||null]);
            await enqueue(c,'photo',result.insertId,'photo:'+result.insertId);
            const [rows]=await c.query('SELECT lm.*,u.full_name AS sender_name,u.avatar_url AS sender_avatar FROM locket_moments lm JOIN users u ON u.id=lm.sender_id WHERE lm.id=?',[result.insertId]);
            return rows[0];
        });
        keep=true;wake(req);res.status(201).json({success:true,data});
    }catch(error){res.status(error.status||500).json({success:false,message:error.status?error.message:'Internal server error.'});}
    finally{if(req.file&&!keep)await require('node:fs/promises').unlink(req.file.path).catch(()=>{});}
};
exports.getFeedMoments=async(req,res)=>{
    try{
        const currentUserId=req.user.id;
        if (req.query.calendarMonth !== undefined) {
            const month = req.query.calendarMonth;
            if (typeof month !== 'string' || !/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) return res.status(400).json({ success: false });
            const now = new Date();
            const index = Number(month.slice(0, 4)) * 12 + Number(month.slice(5)) - 1;
            const current = now.getFullYear() * 12 + now.getMonth();
            if (index > current || index < current - 11) return res.status(400).json({ success: false });
            const [photos] = await db.query(
                `SELECT id, sender_id, image_url, caption, created_at FROM locket_moments
                 WHERE sender_id = ? AND created_at >= ? AND created_at < DATE_ADD(?, INTERVAL 1 MONTH)
                 ORDER BY created_at DESC`, [currentUserId, month + '-01', month + '-01']);
            return res.json({ success: true, data: photos });
        }

        const user=req.user.id,filter=req.query.userId===undefined?null:id(req.query.userId);
        const params=[user,user];
        let sql=`SELECT lm.id,lm.sender_id,lm.image_url,lm.caption,lm.created_at,u.full_name AS sender_name,u.avatar_url AS sender_avatar
         FROM locket_moments lm JOIN users u ON u.id=lm.sender_id
         WHERE (lm.sender_id=? OR EXISTS(SELECT 1 FROM friendships f WHERE f.user_id=? AND f.friend_id=lm.sender_id AND f.status='ACCEPTED'))`;
        if(filter!==null){sql+=' AND lm.sender_id=?';params.push(filter);}
        sql+=' ORDER BY lm.id DESC LIMIT 50';
        const [moments]=await db.query(sql,params);
        if(moments.length){
            const [reactions]=await db.query('SELECT mr.*,u.full_name AS user_name,u.avatar_url FROM moment_reactions mr JOIN users u ON u.id=mr.user_id WHERE mr.moment_id IN (?) ORDER BY mr.created_at',[moments.map(m=>m.id)]);
            for(const moment of moments)moment.reactions=reactions.filter(r=>r.moment_id===moment.id);
        }
        res.json({success:true,data:moments});
    }catch(error){res.status(error.status||500).json({success:false,message:error.status?error.message:'Internal server error.'});}
};
exports.getLatestWidgetMoment=async(req,res)=>{
    try{
        const user=req.user.id,friends=req.query.friendsOnly==='true';
        const [rows]=await db.query(
            `SELECT lm.id,lm.image_url,lm.caption,lm.created_at,u.full_name AS sender_name,u.avatar_url AS sender_avatar FROM locket_moments lm JOIN users u ON u.id=lm.sender_id
             WHERE (EXISTS(SELECT 1 FROM friendships f WHERE f.user_id=? AND f.friend_id=lm.sender_id AND f.status='ACCEPTED') ${friends?'':'OR lm.sender_id=?'}) ORDER BY lm.id DESC LIMIT 1`,friends?[user]:[user,user]);
        res.json({success:true,data:rows[0]||null});
    }catch(error){res.status(500).json({success:false,message:'Internal server error.'});}
};
exports.reactMoment=async(req,res)=>{
    try{
        const moment=id(req.body?.momentId),emoji=text(req.body?.emoji,20),user=req.user.id;
        const [result]=await db.query(
            `INSERT INTO moment_reactions(moment_id,user_id,emoji)
             SELECT lm.id,?,? FROM locket_moments lm WHERE lm.id=? AND (lm.sender_id=? OR EXISTS(SELECT 1 FROM friendships f WHERE f.user_id=? AND f.friend_id=lm.sender_id AND f.status='ACCEPTED'))
             ON DUPLICATE KEY UPDATE emoji=VALUES(emoji),created_at=CURRENT_TIMESTAMP`,[user,emoji,moment,user,user]);
        if(!result.affectedRows)fail(404,'Moment not found.');
        res.json({success:true});
    }catch(error){res.status(error.status||500).json({success:false,message:error.status?error.message:'Internal server error.'});}
};
