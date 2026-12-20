const db=require('../src/config/db');
async function main(){
    try{
        if(process.argv.includes('--retry'))await db.query('UPDATE notification_jobs SET available_at=UTC_TIMESTAMP(3),last_error=NULL WHERE delivered_at IS NULL AND locked_at IS NULL');
        const [[counts]]=await db.query('SELECT COUNT(*) AS total,SUM(delivered_at IS NOT NULL) AS delivered,SUM(delivered_at IS NULL) AS pending,SUM(delivered_at IS NULL AND last_error IS NOT NULL) AS retrying FROM notification_jobs');
        console.log(JSON.stringify(counts));
    }catch(error){console.error('Notification jobs:',error.code||error.name);process.exitCode=1;}
    finally{await db.end();}
}
main();
