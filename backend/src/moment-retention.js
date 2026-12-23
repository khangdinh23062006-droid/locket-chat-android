const db=require('./config/db'),fs=require('fs/promises'),path=require('path');
function cutoff(now=new Date()){
 const p=new Intl.DateTimeFormat('en-CA',{timeZone:'Asia/Ho_Chi_Minh',year:'numeric',month:'2-digit'}).formatToParts(now);
 return p.find(x=>x.type==='year').value+'-'+p.find(x=>x.type==='month').value+'-01 00:00:00';
}
let busy=false;
async function cleanup(){
 if(busy)return;busy=true;let connection;
 try{
  await db.query('CREATE TABLE IF NOT EXISTS moment_file_cleanup (image_url VARCHAR(255) PRIMARY KEY)');
  connection=await db.getConnection();await connection.beginTransaction();
  const boundary=cutoff();
  await connection.query('INSERT IGNORE INTO moment_file_cleanup(image_url) SELECT image_url FROM locket_moments WHERE created_at < ?',[boundary]);
  await connection.query('DELETE FROM locket_moments WHERE created_at < ?',[boundary]);
  await connection.commit();connection.release();connection=null;
  const [files]=await db.query('SELECT image_url FROM moment_file_cleanup');
  for(const file of files){
   const url=file.image_url;
   if(!/^\/uploads\/[A-Za-z0-9_.-]+$/.test(url))continue;
   const [refs]=await db.query('SELECT (SELECT COUNT(*) FROM locket_moments WHERE image_url=?) + (SELECT COUNT(*) FROM users WHERE avatar_url=?) + (SELECT COUNT(*) FROM messages WHERE file_url=?) AS total',[url,url,url]);
   if(Number(refs[0].total)>0)continue;
   try{await fs.unlink(path.join(__dirname,'../uploads',path.basename(url)));}catch(e){if(e.code!=='ENOENT'){console.warn('Moment cleanup file:',e.code);continue;}}
   await db.query('DELETE FROM moment_file_cleanup WHERE image_url=?',[url]);
  }
 }catch(e){if(connection){await connection.rollback();connection.release();}console.error('Moment cleanup:',e.code||e.message);}
 finally{busy=false;}
}
module.exports=()=>{cleanup();const timer=setInterval(cleanup,60000);timer.unref();return timer;};
module.exports.cutoff=cutoff;
