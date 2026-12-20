require('dotenv').config({path:require('node:path').join(__dirname,'../.env')});
const {initializeApp,applicationDefault}=require('firebase-admin/app');
const {getMessaging}=require('firebase-admin/messaging');
async function main(){
    if(!process.env.GOOGLE_APPLICATION_CREDENTIALS||!process.env.ORBIT_TEST_FCM_TOKEN){
        console.error('Set GOOGLE_APPLICATION_CREDENTIALS and ORBIT_TEST_FCM_TOKEN. No notification was sent.');
        process.exitCode=1;return;
    }
    const send=process.argv.includes('--send');
    if(send&&![process.env.ORBIT_TEST_FCM_OWNER,process.env.ORBIT_TEST_FCM_CONVERSATION,process.env.ORBIT_TEST_FCM_MESSAGE].every(value=>/^[1-9][0-9]*$/.test(value||''))){
        console.error('Actual delivery requires ORBIT_TEST_FCM_OWNER, ORBIT_TEST_FCM_CONVERSATION and ORBIT_TEST_FCM_MESSAGE for your test account.');
        process.exitCode=1;return;
    }
    const app=initializeApp({credential:applicationDefault()});
    try{
        await getMessaging(app).send({
            token:process.env.ORBIT_TEST_FCM_TOKEN,
            data:{type:'chat',owner:process.env.ORBIT_TEST_FCM_OWNER||'1',conversation:process.env.ORBIT_TEST_FCM_CONVERSATION||'1',id:process.env.ORBIT_TEST_FCM_MESSAGE||'1',sender:'Orbit test'},
            android:{priority:'high',ttl:60000}
        },!send);
        console.log(send?'FCM accepted the test message. Verify receipt on the configured device.':'FCM dry-run accepted. No device notification was sent.');
    }catch(error){console.error('FCM test failed:',error.code||error.name);process.exitCode=1;}
    finally{await require('firebase-admin/app').deleteApp(app);}
}
main();
