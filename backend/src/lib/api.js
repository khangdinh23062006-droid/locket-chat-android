class ApiError extends Error {
    constructor(status, message) { super(message); this.status=status; }
}
const fail=(status,message)=>{throw new ApiError(status,message);};
const id=value=>{
    if(typeof value !== 'string' && typeof value !== 'number') fail(400,'Invalid ID.');
    const result=Number(value);
    if(!Number.isSafeInteger(result)||result<=0) fail(400,'Invalid ID.');
    return result;
};
const text=(value,max,optional=false)=>{
    if(optional && value===undefined) return '';
    if(typeof value!=='string'||!value.trim()||value.trim().length>max) fail(400,'Invalid text.');
    return value.trim();
};
const page=query=>{
    const limit=query.limit===undefined?30:Number(query.limit);
    const before=query.beforeId===undefined?Number.MAX_SAFE_INTEGER:id(query.beforeId);
    if(!Number.isInteger(limit)||limit<1||limit>100) fail(400,'Invalid page size.');
    return {limit,before};
};
const like=value=>'%'+value.replace(/[=%_]/g,'=$&')+'%';
const asyncRoute=fn=>(req,res,next)=>Promise.resolve(fn(req,res)).catch(next);
async function transaction(db,fn) {
    const connection=await db.getConnection();
    try {await connection.beginTransaction(); const result=await fn(connection);await connection.commit();return result;}
    catch(error) {await connection.rollback().catch(()=>{});throw error;}
    finally {connection.release();}
}
module.exports={ApiError,fail,id,text,page,like,asyncRoute,transaction};
