const {fail}=require('./api');
const {enqueue}=require('./outbox');
async function access(connection,space,user,{admin=false,lock=false}={}) {
    const [rows]=await connection.query('SELECT * FROM spaces WHERE id=? AND archived_at IS NULL'+(lock?' FOR UPDATE':''),[space]);
    if(!rows.length)fail(404,'Space not found.');
    const [members]=await connection.query('SELECT role FROM space_members WHERE space_id=? AND user_id=?',[space,user]);
    if(!members.length)fail(404,'Space not found.');
    const role=members[0].role;
    if(admin&&!['OWNER','ADMIN'].includes(role))fail(403,'Space administrator required.');
    return {...rows[0],role};
}
async function announce(c,space,actor,kind,resource) {
    await c.query(
        'INSERT INTO user_notifications(user_id,space_id,actor_id,kind,resource_id) SELECT user_id,?,?,?,? FROM space_members WHERE space_id=? AND user_id<>? ON DUPLICATE KEY UPDATE id=id',
        [space,actor,kind,resource,space,actor]);
    const [rows]=await c.query('SELECT id FROM user_notifications WHERE space_id=? AND actor_id=? AND kind=? AND resource_id=?',[space,actor,kind,resource]);
    for(const row of rows)await enqueue(c,'space',row.id,'space_notification:'+row.id);
}
function optionalText(value,max) {
    if(value===undefined||value===null)return '';
    if(typeof value!=='string'||value.length>max)fail(400,'Invalid description.');
    return value.trim();
}
function date(value,optional=false) {
    if((value===undefined||value===null)&&optional)return null;
    if(typeof value!=='string'&&typeof value!=='number')fail(400,'Invalid date.');
    const parsed=new Date(value);
    if(!Number.isFinite(parsed.getTime()))fail(400,'Invalid date.');
    return parsed;
}
module.exports={access,announce,optionalText,date};
