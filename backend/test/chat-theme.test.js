const {test}=require('node:test'),assert=require('node:assert/strict'),vm=require('node:vm'),fs=require('node:fs');
function api(member){
 const events=[],writes=[];
 const db={query:async(sql,args)=>{
 if(sql.startsWith('UPDATE')){if(member)writes.push(args);return [{}];}
 return [member?[{user_id:2,theme_key:'rose'}]:[]];
 }};
 const c={exports:{},require:()=>db};vm.runInNewContext(fs.readFileSync(__dirname+'/../src/controllers/chat-theme.controller.js','utf8'),c);
 const req={params:{conversationId:'1'},user:{id:2},body:{theme:'rose'},app:{get:()=>({to:()=>({emit:(e,d)=>events.push(d)})})}};
 const res={code:200,sendStatus(n){this.code=n;return this;},json(data){this.data=data;return this;}};
 return {controller:c.exports,req,res,events,writes};
}
test('any chat member can change a permitted color',async()=>{const x=api(true);await x.controller.set(x.req,x.res);assert.equal(x.res.code,200);assert.equal(x.events[0].theme,'rose');assert.equal(x.writes.length,1);});
test('outsider cannot change or read chat color',async()=>{const x=api(false);await x.controller.set(x.req,x.res);assert.equal(x.res.code,403);assert.equal(x.events.length,0);assert.equal(x.writes.length,0);await x.controller.get(x.req,x.res);assert.equal(x.res.code,403);});
test('unknown color is rejected',async()=>{const x=api(true);x.req.body.theme='invalid';await x.controller.set(x.req,x.res);assert.equal(x.res.code,400);assert.equal(x.writes.length,0);});
