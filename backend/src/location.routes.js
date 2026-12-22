const express = require('express');
const db = require('./config/db');
const verifyToken = require('./middlewares/auth.middleware');
const router = express.Router();
router.use(verifyToken);

function position(body) {
    return typeof body.latitude === 'number' && Number.isFinite(body.latitude) &&
        body.latitude >= -90 && body.latitude <= 90 &&
        typeof body.longitude === 'number' && Number.isFinite(body.longitude) &&
        body.longitude >= -180 && body.longitude <= 180;
}

router.post('/conversations/:id', async (req, res) => {
    const conversationId = Number(req.params.id);
    if (!Number.isSafeInteger(conversationId) || conversationId <= 0 || !position(req.body || {})) return res.sendStatus(400);
    try {
        const [result] = await db.query(
            `INSERT INTO location_shares (conversation_id, owner_id, latitude, longitude, expires_at)
             SELECT conversation_id, user_id, ?, ?, DATE_ADD(UTC_TIMESTAMP(3), INTERVAL 15 MINUTE)
             FROM conversation_members WHERE conversation_id = ? AND user_id = ?`,
            [req.body.latitude, req.body.longitude, conversationId, req.user.id]);
        if (!result.affectedRows) return res.sendStatus(404);
        res.status(201).json({id: result.insertId});
    } catch (error) {
        console.error('Create location share:', error.code);
        res.sendStatus(500);
    }
});

router.put('/:id', async (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isSafeInteger(id) || id <= 0 || !position(req.body || {})) return res.sendStatus(400);
    try {
        const [result] = await db.query(
            `UPDATE location_shares s JOIN conversation_members cm
             ON cm.conversation_id=s.conversation_id AND cm.user_id=s.owner_id
             SET s.latitude=?, s.longitude=?, s.updated_at=UTC_TIMESTAMP(3)
             WHERE s.id=? AND s.owner_id=? AND s.stopped_at IS NULL AND s.expires_at>UTC_TIMESTAMP(3)`,
            [req.body.latitude, req.body.longitude, id, req.user.id]);
        res.sendStatus(result.affectedRows ? 204 : 404);
    } catch (error) {
        console.error('Update location share:', error.code);
        res.sendStatus(500);
    }
});

router.get('/conversations/:id', async (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isSafeInteger(id) || id <= 0) return res.sendStatus(400);
    try {
        const [members] = await db.query('SELECT 1 FROM conversation_members WHERE conversation_id=? AND user_id=?', [id, req.user.id]);
        if (!members.length) return res.sendStatus(404);
        const [shares] = await db.query(
            `SELECT s.id,s.owner_id,s.latitude,s.longitude,s.updated_at,s.expires_at,u.full_name AS owner_name
             FROM location_shares s
             JOIN users u ON u.id=s.owner_id
             JOIN conversation_members cm ON cm.conversation_id=s.conversation_id AND cm.user_id=s.owner_id
             WHERE s.conversation_id=? AND s.stopped_at IS NULL AND s.expires_at>UTC_TIMESTAMP(3)`, [id]);
        res.json({data: shares});
    } catch (error) {
        console.error('Read location share:', error.code);
        res.sendStatus(500);
    }
});

router.delete('/:id', async (req, res) => {
    const id = Number(req.params.id);
    if (!Number.isSafeInteger(id) || id <= 0) return res.sendStatus(400);
    try {
        const [result] = await db.query(
            'UPDATE location_shares SET stopped_at=UTC_TIMESTAMP(3),latitude=0,longitude=0 WHERE id=? AND owner_id=? AND stopped_at IS NULL',
            [id, req.user.id]);
        res.sendStatus(result.affectedRows ? 204 : 404);
    } catch (error) {
        console.error('Stop location share:', error.code);
        res.sendStatus(500);
    }
});
module.exports = router;
