const {randomUUID}=require('node:crypto');
async function enqueue(connection,kind,resourceId,key,payload=null) {
    await connection.query(
        'INSERT INTO notification_jobs (kind,resource_id,dedupe_key,payload,available_at) VALUES (?,?,?,?,UTC_TIMESTAMP(3)) ON DUPLICATE KEY UPDATE dedupe_key=dedupe_key',
        [kind,resourceId,key,payload===null?null:JSON.stringify(payload)]);
}
function createDispatcher({db,getIO=()=>null,getPush=()=>({}),logger=console}) {
    let running=false,timer,stopped=false;
    async function deliver(job) {
        const io=getIO(),push=getPush();
        if(job.kind==='chat'||job.kind==='chat_updated') {
            const [rows]=await db.query('SELECT m.*,u.full_name AS sender_name,u.avatar_url AS sender_avatar FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.id=?',[job.resource_id]);
            if(!rows.length)return;
            const message=rows[0];
            const [members]=await db.query('SELECT user_id FROM conversation_members WHERE conversation_id=?',[message.conversation_id]);
            for(const member of members) {
                io?.to('user_'+member.user_id).emit(job.kind==='chat'?'new_message':'message_updated',message);
                io?.to('user_'+member.user_id).emit('conversation_changed');
            }
            if(job.kind==='chat'&&!message.deleted_at)await push.pushChat?.(members.map(m=>m.user_id).filter(user=>Number(user)!==Number(message.sender_id)),message);
        } else if(job.kind==='photo') {
            const [rows]=await db.query('SELECT m.*,u.full_name AS sender_name FROM locket_moments m JOIN users u ON u.id=m.sender_id WHERE m.id=?',[job.resource_id]);
            if(!rows.length)return;
            const [members]=await db.query("SELECT user_id FROM friendships WHERE friend_id=? AND status='ACCEPTED'",[rows[0].sender_id]);
            for(const member of members)io?.to('user_'+member.user_id).emit('moment_broadcast',{id:rows[0].id});
            await push.pushPhoto?.(rows[0].sender_id,rows[0]);
        } else if(job.kind==='conversation') {
            const payload=typeof job.payload==='string'?JSON.parse(job.payload):job.payload;
            for(const user of payload?.members||[])io?.to('user_'+user).emit('conversation_changed');
        } else if(job.kind==='space') {
            const [notifications]=await db.query(
                'SELECT n.id,n.user_id,n.space_id,n.kind,n.resource_id FROM user_notifications n JOIN space_members sm ON sm.space_id=n.space_id AND sm.user_id=n.user_id JOIN spaces s ON s.id=n.space_id AND s.archived_at IS NULL WHERE n.id=?',[job.resource_id]);
            for(const notification of notifications)io?.to('user_'+notification.user_id).emit('notification',notification);
        }
    }
    async function runOnce() {
        if(running||stopped)return 0;
        running=true;let processed=0;
        try {
            for(let i=0;i<50&&!stopped;i++) {
                const connection=await db.getConnection();let job;
                const token=randomUUID();
                try {
                    await connection.beginTransaction();
                    const [rows]=await connection.query(
                        'SELECT * FROM notification_jobs WHERE delivered_at IS NULL AND available_at<=UTC_TIMESTAMP(3) AND (locked_at IS NULL OR locked_at<DATE_SUB(UTC_TIMESTAMP(3),INTERVAL 2 MINUTE)) ORDER BY id LIMIT 1 FOR UPDATE SKIP LOCKED');
                    job=rows[0];
                    if(job)await connection.query('UPDATE notification_jobs SET locked_at=UTC_TIMESTAMP(3),lock_token=?,attempts=attempts+1 WHERE id=?',[token,job.id]);
                    await connection.commit();
                }catch(error){await connection.rollback().catch(()=>{});throw error;}
                finally{connection.release();}
                if(!job)break;
                try {
                    await deliver(job);
                    await db.query('UPDATE notification_jobs SET delivered_at=UTC_TIMESTAMP(3),locked_at=NULL,lock_token=NULL,last_error=NULL WHERE id=? AND lock_token=?',[job.id,token]);
                } catch(error) {
                    const backoff=Math.min(3600,2**Math.min(job.attempts+1,12));
                    await db.query('UPDATE notification_jobs SET available_at=DATE_ADD(UTC_TIMESTAMP(3),INTERVAL ? SECOND),locked_at=NULL,lock_token=NULL,last_error=? WHERE id=? AND lock_token=?',
                        [backoff,String(error.code||error.name||'DELIVERY_ERROR').slice(0,100),job.id,token]);
                    logger.warn('Notification delivery deferred:',error.code||error.name);
                }
                processed++;
            }
        }finally{running=false;}
        return processed;
    }
    function kick(){runOnce().catch(error=>logger.warn('Notification worker:',error.code||error.name));}
    return {runOnce,kick,async idle(){while(running)await new Promise(resolve=>setTimeout(resolve,10));},start(){stopped=false;timer=setInterval(kick,1000);timer.unref();kick();},
        async stop(){stopped=true;clearInterval(timer);while(running)await new Promise(resolve=>setTimeout(resolve,20));}};
}
function wake(req){try{req.app?.locals?.dispatcher?.kick();}catch(error){console.warn('Worker wake deferred:',error.code||error.name);}}
module.exports={enqueue,createDispatcher,wake};
