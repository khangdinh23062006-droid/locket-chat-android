// Starts an isolated Windows MySQL instance; never changes the installed MySQL service.
const fs=require('node:fs/promises'),path=require('node:path'),net=require('node:net');
const {spawn}=require('node:child_process');
const {once}=require('node:events');
const mysql=require('mysql2/promise');

async function freePort(){
    const probe=net.createServer();await new Promise((resolve,reject)=>{probe.once('error',reject);probe.listen(0,'127.0.0.1',resolve);});
    const port=probe.address().port;await new Promise(resolve=>probe.close(resolve));return port;
}
async function run(executable,args,options={}){
    const child=spawn(executable,args,{windowsHide:true,stdio:'inherit',...options});
    const [code]=await once(child,'exit');if(code!==0)throw new Error('Command exited with '+code);
}
async function main(){
    const binary=process.env.ORBIT_MYSQLD||'C:/Program Files/MySQL/MySQL Server 8.0/bin/mysqld.exe';
    await fs.access(binary);
    const tools=path.resolve(__dirname,'../../.tools');await fs.mkdir(tools,{recursive:true});
    const directory=await fs.mkdtemp(path.join(tools,'mysql-isolated-'));
    const data=path.join(directory,'data');await fs.mkdir(data);
    const port=await freePort();let server,connection,log;
    try {
        log=await fs.open(path.join(directory,'server.log'),'w');
        const base=path.dirname(path.dirname(binary));
        await run(binary,['--no-defaults','--initialize-insecure','--datadir='+data,'--basedir='+base,'--console'],{stdio:['ignore',log.fd,log.fd]});
        server=spawn(binary,['--no-defaults','--datadir='+data,'--port='+port,'--mysqlx=OFF','--bind-address=127.0.0.1','--console'],
            {windowsHide:true,stdio:['ignore',log.fd,log.fd]});
        for(let i=0;i<60;i++){
            if(server.exitCode!==null)throw new Error('Isolated MySQL failed to start.');
            try{
                connection=await mysql.createConnection({host:'127.0.0.1',port,user:'root',password:'',connectTimeout:1000});
                const [[identity]]=await connection.query('SELECT @@datadir AS data_directory');
                if(path.resolve(identity.data_directory).toLowerCase()!==path.resolve(data).toLowerCase()){
                    await connection.end();connection=null;
                    throw new Error('Unexpected MySQL instance on the temporary port.');
                }
                break;
            }
            catch(error){await new Promise(resolve=>setTimeout(resolve,250));}
        }
        if(!connection)throw new Error('Isolated MySQL startup timed out.');
        console.log('Testing on isolated MySQL localhost:'+port);
        await run(process.execPath,['--test','integration/mysql.js'],{
            cwd:path.resolve(__dirname,'..'),env:{...process.env,DB_HOST:'127.0.0.1',DB_PORT:String(port),DB_USER:'root',DB_PASSWORD:'',DB_NAME:'orbit_isolated',ORBIT_PUSH_ENABLED:'false'}
        });
    } finally {
        if(server&&server.exitCode===null){
            const exited=once(server,'exit');
            if(connection)await connection.query('SHUTDOWN').catch(()=>{});
            else server.kill();
            let deadline;
            await Promise.race([exited,new Promise(resolve=>{deadline=setTimeout(()=>{server.kill();resolve();},10000);})]);
            clearTimeout(deadline);
        }
        if(connection)await connection.end().catch(()=>{});
        if(log)await log.close();
        // Only remove the mkdtemp directory created above, beneath this repository's .tools.
        if(path.dirname(directory)!==tools||!path.basename(directory).startsWith('mysql-isolated-'))throw new Error('Unexpected temporary directory');
        await fs.rm(directory,{recursive:true,force:true,maxRetries:5,retryDelay:200});
    }
}
main().catch(error=>{console.error('Isolated MySQL test failed:',error.code||error.message);process.exitCode=1;});
