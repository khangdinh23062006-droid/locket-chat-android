const db = require('../config/db');

async function changeGroup(req, res, action) {
    const id = Number(req.params.conversationId);
    if (!Number.isSafeInteger(id) || id <= 0) return res.status(400).json({ success: false });
    const title = req.body.title;
    const memberId = Number(req.body.memberId);
    if (action === 'rename' && (typeof title !== 'string' || !title.trim() || title.trim().length > 100))
        return res.status(400).json({ success: false, message: 'Invalid group name.' });
    if (action === 'add' && (!Number.isSafeInteger(memberId) || memberId <= 0 || memberId === Number(req.user.id)))
        return res.status(400).json({ success: false, message: 'Invalid member.' });
    let connection;
    let recipients = [];
    try {
        connection = await db.getConnection();
        await connection.beginTransaction();
        const [groups] = await connection.query(
            "SELECT id FROM conversations WHERE id = ? AND type = 'GROUP' FOR UPDATE", [id]);
        const [roles] = await connection.query(
            "SELECT role FROM conversation_members WHERE conversation_id = ? AND user_id = ?", [id, req.user.id]);
        if (!groups.length || roles[0]?.role !== 'ADMIN') {
            await connection.rollback();
            return res.status(403).json({ success: false, message: 'Group admin required.' });
        }
        if (action === 'rename') {
            await connection.query('UPDATE conversations SET title = ? WHERE id = ?', [title.trim(), id]);
        } else {
            const [friends] = await connection.query(
                "SELECT friend_id FROM friendships WHERE user_id = ? AND friend_id = ? AND status = 'ACCEPTED'",
                [req.user.id, memberId]);
            const [members] = await connection.query(
                'SELECT user_id FROM conversation_members WHERE conversation_id = ? AND user_id = ?', [id, memberId]);
            if (!friends.length || members.length) {
                await connection.rollback();
                return res.status(409).json({ success: false, message: 'Select a friend outside the group.' });
            }
            await connection.query(
                "INSERT INTO conversation_members (conversation_id, user_id, role) VALUES (?, ?, 'MEMBER')", [id, memberId]);
        }
        const [members] = await connection.query('SELECT user_id FROM conversation_members WHERE conversation_id = ?', [id]);
        recipients = members.map(m => m.user_id);
        await connection.commit();
    } catch (error) {
        if (connection) await connection.rollback();
        console.error('Group settings error:', error);
        return res.status(500).json({ success: false });
    } finally {
        if (connection) connection.release();
    }
    const io = req.app.get('io');
    if (io) for (const userId of recipients) io.to('user_' + userId).emit('conversation_changed');
    return res.json({ success: true });
}

exports.rename = (req, res) => changeGroup(req, res, 'rename');
exports.addMember = (req, res) => changeGroup(req, res, 'add');
exports.getSettings = async (req, res) => {
    try {
        const id = Number(req.params.conversationId);
        if (!Number.isSafeInteger(id) || id <= 0) return res.status(400).json({ success: false });
        const [rows] = await db.query(
            "SELECT c.title, cm.role FROM conversations c JOIN conversation_members cm ON cm.conversation_id = c.id WHERE c.id = ? AND c.type = 'GROUP' AND cm.user_id = ?",
            [id, req.user.id]);
        if (!rows.length) return res.status(403).json({ success: false });
        const [members] = await db.query('SELECT user_id FROM conversation_members WHERE conversation_id = ?', [id]);
        return res.json({ success: true, data: { ...rows[0], memberIds: members.map(m => m.user_id) } });
    } catch (error) {
        console.error('Group settings error:', error);
        return res.status(500).json({ success: false });
    }
};
