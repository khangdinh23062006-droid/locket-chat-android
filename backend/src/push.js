const express = require('express');
const db = require('./config/db');
const verifyToken = require('./middlewares/auth.middleware');
const { initializeApp, applicationDefault } = require('firebase-admin/app');
const { getMessaging } = require('firebase-admin/messaging');

const router = express.Router();
router.use(verifyToken);
router.put('/device', updateDevice);
router.delete('/device', updateDevice);
async function updateDevice(req, res) {
    const token = req.body?.token;
    if (typeof token !== 'string' || !/^[\x21-\x7e]{1,512}$/.test(token)) return res.sendStatus(400);
    try {
        if (req.method === 'PUT') {
            await db.query('INSERT INTO push_devices(token,user_id) VALUES (?,?) ON DUPLICATE KEY UPDATE user_id=VALUES(user_id)', [token, req.user.id]);
        } else {
            await db.query('DELETE FROM push_devices WHERE token=? AND user_id=?', [token, req.user.id]);
        }
        res.sendStatus(204);
    } catch (error) {
        console.error('Push device update:', error.code);
        res.sendStatus(500);
    }
}

function configure(app) {
    app.use('/api/push', router);
    if (process.env.ORBIT_PUSH_ENABLED !== 'true') return;
    const messaging = getMessaging(initializeApp({ credential: applicationDefault() }));
    async function deliver(recipients, payload) {
        if (!recipients.length) return;
        const [devices] = await db.query('SELECT token,user_id FROM push_devices WHERE user_id IN (?)', [recipients]);
        for (let i = 0; i < devices.length; i += 500) {
            const batch = devices.slice(i, i + 500);
            const results = await messaging.sendEach(batch.map(device => ({
                token: device.token, data: { ...payload, owner: String(device.user_id) },
                android: { priority: 'high', ttl: 3600000 }
            })));
            let temporaryFailure;
            for (const [index, result] of results.responses.entries()) {
                if (result.error?.code === 'messaging/registration-token-not-registered') {
                    await db.query('DELETE FROM push_devices WHERE token=? AND user_id=?', [batch[index].token, batch[index].user_id]);
                } else if (result.error?.code==='messaging/invalid-registration-token') {
                    await db.query('DELETE FROM push_devices WHERE token=? AND user_id=?',[batch[index].token,batch[index].user_id]);
                } else if (result.error) temporaryFailure=Object.assign(new Error('Push delivery failed'),{code:result.error.code});
            }
            if(temporaryFailure)throw temporaryFailure;
        }
    }
    app.locals.pushPhoto = async (sender, moment) => {
        const [rows] = await db.query("SELECT user_id FROM friendships WHERE friend_id=? AND status='ACCEPTED' AND user_id<>?", [sender, sender]);
        await deliver(rows.map(row => row.user_id), {
            type: 'photo', id: String(moment.id), image: moment.image_url,
            sender: moment.sender_name, caption: Array.from(moment.caption || '').slice(0, 120).join('')
        });
    };
    app.locals.pushChat = (recipients, msg) => deliver(recipients, {
        type: 'chat', id: String(msg.id), conversation: String(msg.conversation_id), sender: msg.sender_name
    });
}
module.exports = configure;
