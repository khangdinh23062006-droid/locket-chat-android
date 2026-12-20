const {test}=require('node:test');
const assert=require('node:assert/strict');
const http=require('node:http');
const jwt=require('jsonwebtoken');
const {Server}=require('socket.io');
const {io:client}=require('socket.io-client');
const configure=require('../src/sockets/chat.socket');

test('real Socket.IO connection verifies JWT and isolates account rooms',async t=>{
    const server=http.createServer();
    const io=new Server(server); configure(io);
    t.after(()=>new Promise(resolve=>io.close(resolve)));
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
    const base='http://127.0.0.1:'+server.address().port;
    const secret=process.env.JWT_SECRET||'locket_chat_super_secret_jwt_key_2026';
    const connect=async id=>{
        const socket=client(base,{auth:{token:jwt.sign({id},secret)},transports:['websocket'],forceNew:true,reconnection:false});
        t.after(()=>socket.disconnect());
        await new Promise((resolve,reject)=>{socket.once('connect',resolve);socket.once('connect_error',reject);});
        return socket;
    };
    const first=await connect(1),second=await connect(2);
    const received=[];
    second.on('new_message',msg=>received.push(msg));
    const got=new Promise(resolve=>first.once('new_message',resolve));
    io.to('user_1').emit('new_message',{id:9});
    assert.equal((await got).id,9);
    await new Promise(resolve=>setTimeout(resolve,80));
    assert.equal(received.length,0);
    first.emit('send_message',{conversation_id:7,content:'forged'});
    await new Promise(resolve=>setTimeout(resolve,80));
    assert.equal(received.length,0);
});
test('real Socket.IO rejects invalid and expired tokens',async t=>{
    const server=http.createServer(),io=new Server(server);configure(io);
    t.after(()=>new Promise(resolve=>io.close(resolve)));
    await new Promise(resolve=>server.listen(0,'127.0.0.1',resolve));
    for(const token of ['forged',jwt.sign({id:1},process.env.JWT_SECRET||'locket_chat_super_secret_jwt_key_2026',{expiresIn:-1})]){
        const socket=client('http://127.0.0.1:'+server.address().port,{auth:{token},transports:['websocket'],forceNew:true,reconnection:false});
        const error=await new Promise(resolve=>socket.once('connect_error',resolve));
        assert.match(error.message,/Authentication/);socket.disconnect();
    }
});
