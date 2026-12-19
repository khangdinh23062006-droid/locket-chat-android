const express = require('express');
const fs = require('fs');
const db = require('./config/db');
const auth = require('./middlewares/auth.middleware');
const path = require('path');
const crypto = require('crypto');
const multer = require('multer');
const privateDir = path.join(__dirname, '../private_uploads');
fs.mkdirSync(privateDir, {recursive: true});
const upload = multer({storage: multer.diskStorage({
    destination: privateDir,
    filename: (req, file, done) => done(null, crypto.randomUUID())
}), limits: {fileSize: 20 * 1024 * 1024}});
const router = express.Router();
router.use(auth);

router.get('/', async (req, res) => {
    try {
        const [rows] = await db.query(
            `SELECT m.id, m.title, m.place, CONCAT('/api/meetups/',m.id,'/image') AS image_url, m.starts_at, m.creator_id,
                    m.conversation_id, u.full_name AS creator_name, r.response AS my_response,
                    (SELECT COUNT(*) FROM meetup_responses x JOIN conversation_members member
                     ON member.conversation_id=m.conversation_id AND member.user_id=x.user_id
                     WHERE x.meetup_id=m.id AND x.response='GOING') AS going_count,
                    (SELECT COUNT(*) FROM meetup_responses x JOIN conversation_members member
                     ON member.conversation_id=m.conversation_id AND member.user_id=x.user_id
                     WHERE x.meetup_id=m.id AND x.response='ARRIVED') AS arrived_count
             FROM meetups m JOIN conversation_members cm ON cm.conversation_id=m.conversation_id AND cm.user_id=?
             JOIN users u ON u.id=m.creator_id
             LEFT JOIN meetup_responses r ON r.meetup_id=m.id AND r.user_id=?
             WHERE m.starts_at >= NOW()
             ORDER BY m.starts_at ASC LIMIT 50`, [req.user.id, req.user.id]);
        res.json({data: rows});
    } catch (error) { console.error('List meetups:', error.code); res.sendStatus(500); }
});

router.post('/', upload.single('image'), async (req, res) => {
    let keep = false;
    let connection;
    try {
        const conversation = Number(req.body.conversationId);
        const title = String(req.body.title || '').trim();
        const place = String(req.body.place || '').trim();
        const timestamp = Number(req.body.startsAt);
        const clientId = req.body.clientRequestId;
        if (!req.file || !req.file.mimetype.startsWith('image/') ||
            !Number.isSafeInteger(conversation) || conversation <= 0 ||
            !title || title.length > 100 || !place || place.length > 200 ||
            typeof clientId !== 'string' || !/^[0-9a-f-]{36}$/i.test(clientId) ||
            !Number.isSafeInteger(timestamp) || timestamp <= Date.now() || timestamp > Date.now() + 366 * 86400000) {
            return res.sendStatus(400);
        }
        connection = await db.getConnection();
        await connection.beginTransaction();
        const [result] = await connection.query(
            `INSERT INTO meetups(conversation_id,creator_id,client_request_id,image_url,title,place,starts_at)
             SELECT cm.conversation_id,cm.user_id,?,?,?,?,FROM_UNIXTIME(?/1000)
             FROM conversation_members cm WHERE cm.conversation_id=? AND cm.user_id=?`,
            [clientId, req.file.filename, title, place, timestamp, conversation, req.user.id]);
        if (!result.affectedRows) { await connection.rollback(); return res.sendStatus(404); }
        const imageUrl = `/api/meetups/${result.insertId}/image`;
        const [users] = await connection.query('SELECT full_name FROM users WHERE id=?', [req.user.id]);
        const message = `${title}\n${place}\n${new Date(timestamp).toISOString()}`;
        const [messageResult] = await connection.query(
            `INSERT INTO messages(conversation_id,sender_id,message_type,content,file_url,file_name)
             VALUES (?,?,'MOMENT',?,?,?)`,
            [conversation,req.user.id,message,imageUrl,`${req.user.id}|${users[0].full_name}`]);
        const [messages] = await connection.query(
            `SELECT m.*, u.full_name AS sender_name, u.avatar_url AS sender_avatar
             FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.id=?`, [messageResult.insertId]);
        await connection.query('UPDATE conversations SET updated_at=NOW() WHERE id=?', [conversation]);
        await connection.commit();
        keep = true;
        res.status(201).json({id: result.insertId});
        try {
            const [members] = await db.query('SELECT user_id FROM conversation_members WHERE conversation_id=?', [conversation]);
            const io = req.app.get('io');
            if (io) for (const member of members) {
                io.to(`user_${member.user_id}`).emit('new_message', messages[0]);
                io.to(`user_${member.user_id}`).emit('conversation_changed');
            }
            if (req.app.locals.pushChat) {
                await req.app.locals.pushChat(members.map(member => member.user_id)
                    .filter(id => Number(id) !== Number(req.user.id)), messages[0]);
            }
        } catch (error) { console.warn('Meetup notification:', error.code); }
    } catch (error) {
        if (connection) await connection.rollback().catch(() => {});
        if (error.code === 'ER_DUP_ENTRY') {
            const [existing] = await db.query(
                'SELECT id FROM meetups WHERE creator_id=? AND client_request_id=?',
                [req.user.id, req.body.clientRequestId]);
            if (existing.length) return res.status(200).json({id: existing[0].id});
        }
        console.error('Create meetup:', error.code); if (!res.headersSent) res.sendStatus(500);
    } finally {
        if (connection) connection.release();
        if (req.file && !keep) fs.unlink(req.file.path, () => {});
    }
});

router.get('/:id/image', async (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isSafeInteger(id) || id <= 0) return res.sendStatus(400);
    try {
        const [rows] = await db.query(
            `SELECT m.image_url FROM meetups m JOIN conversation_members cm ON cm.conversation_id=m.conversation_id
             WHERE m.id=? AND cm.user_id=?`, [id, req.user.id]);
        if (!rows.length || !/^[0-9a-f-]{36}$/i.test(rows[0].image_url)) return res.sendStatus(404);
        res.sendFile(path.join(privateDir, rows[0].image_url));
    } catch (error) { console.error('Meetup image:', error.code); res.sendStatus(500); }
});

router.put('/:id/response', async (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isSafeInteger(id) || id <= 0 || !['GOING', 'ARRIVED'].includes(req.body?.response)) return res.sendStatus(400);
    try {
        const [members] = await db.query(
            `SELECT 1 FROM meetups m JOIN conversation_members cm ON cm.conversation_id=m.conversation_id
             WHERE m.id=? AND cm.user_id=?`, [id, req.user.id]);
        if (!members.length) return res.sendStatus(404);
        await db.query(
            `INSERT INTO meetup_responses(meetup_id,user_id,response)
             SELECT m.id,cm.user_id,? FROM meetups m
             JOIN conversation_members cm ON cm.conversation_id=m.conversation_id
             WHERE m.id=? AND cm.user_id=?
             ON DUPLICATE KEY UPDATE response=VALUES(response)`,
            [req.body.response,id,req.user.id]);
        res.sendStatus(204);
    } catch (error) { console.error('Respond meetup:', error.code); res.sendStatus(500); }
});
module.exports = router;
