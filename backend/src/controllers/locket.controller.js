const db = require('../config/db');

// Gửi khoảnh khắc Locket (Chụp từ CameraX)
exports.sendMoment = async (req, res) => {
    try {
        const userId = req.user.id;
        const { caption } = req.body;

        if (!req.file) {
            return res.status(400).json({ success: false, message: 'Image file is required.' });
        }

        const imageUrl = `/uploads/${req.file.filename}`;

        const [result] = await db.query(
            'INSERT INTO locket_moments (sender_id, image_url, caption) VALUES (?, ?, ?)',
            [userId, imageUrl, caption || null]
        );

        const [moment] = await db.query(
            `SELECT lm.*, u.full_name as sender_name, u.avatar_url as sender_avatar
             FROM locket_moments lm
             JOIN users u ON u.id = lm.sender_id
             WHERE lm.id = ?`,
            [result.insertId]
        );

        req.app.locals?.pushPhoto?.(userId, moment[0]).catch(e => console.warn('Photo push:', e.code || e.name));
        return res.status(201).json({ success: true, message: 'Moment posted successfully.', data: moment[0] });
    } catch (error) {
        console.error('SendMoment error:', error);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    }
};

// Lấy khoảnh khắc Locket mới nhất của bạn bè (Dành cho Android Home Screen Widget)
exports.getLatestWidgetMoment = async (req, res) => {
    try {
        const userId = req.user.id;

        const friendsOnly = req.query.friendsOnly === 'true';
        const [moments] = await db.query(
            `SELECT lm.id, lm.image_url, lm.caption, lm.created_at,
                    u.full_name as sender_name, u.avatar_url as sender_avatar
             FROM locket_moments lm
             JOIN users u ON u.id = lm.sender_id
             WHERE lm.sender_id IN (
                 SELECT friend_id FROM friendships WHERE user_id = ? AND status = 'ACCEPTED'
             ) ${friendsOnly ? 'AND lm.sender_id <> ?' : 'OR lm.sender_id = ?'}
             ORDER BY lm.created_at DESC, lm.id DESC
             LIMIT 1`,
            [userId, userId]
        );

        if (moments.length === 0) {
            if (friendsOnly) return res.json({ success: true, data: null });
            return res.status(200).json({
                success: true,
                data: {
                    imageUrl: '/uploads/default_moment.png',
                    caption: 'Chưa có khoảnh khắc nào. Hãy chụp ảnh đầu tiên!',
                    senderName: 'Locket Chat'
                }
            });
        }

        return res.status(200).json({ success: true, data: moments[0] });
    } catch (error) {
        console.error('GetLatestWidgetMoment error:', error);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    }
};

// Lấy danh sách dòng thời gian tất cả khoảnh khắc Locket
exports.getFeedMoments = async (req, res) => {
    try {
        const currentUserId = req.user.id;
        const filterUserId = req.query.userId;
        if (req.query.calendarMonth !== undefined) {
            const month = req.query.calendarMonth;
            if (!/^\d{4}-(0[1-9]|1[0-2])$/.test(month)) return res.status(400).json({ success: false });
            const now = new Date();
            const index = Number(month.slice(0, 4)) * 12 + Number(month.slice(5)) - 1;
            const current = now.getFullYear() * 12 + now.getMonth();
            if (index > current || index < current - 11) return res.status(400).json({ success: false });
            const [photos] = await db.query(
                `SELECT id, sender_id, image_url, caption, created_at FROM locket_moments
                 WHERE sender_id = ? AND created_at >= ? AND created_at < DATE_ADD(?, INTERVAL 1 MONTH)
                 ORDER BY created_at DESC`, [currentUserId, month + '-01', month + '-01']);
            return res.json({ success: true, data: photos });
        }

        let query = `
            SELECT lm.id, lm.sender_id, lm.image_url, lm.caption, lm.created_at,
                   u.full_name as sender_name, u.avatar_url as sender_avatar
            FROM locket_moments lm
            JOIN users u ON u.id = lm.sender_id
            WHERE `;
        const params = [];

        if (filterUserId) {
            query += `lm.sender_id = ? `;
            params.push(filterUserId);
        } else {
            query += `(lm.sender_id IN (
                SELECT friend_id FROM friendships WHERE user_id = ? AND status = 'ACCEPTED'
            ) OR lm.sender_id = ?) `;
            params.push(currentUserId, currentUserId);
        }

        query += `ORDER BY lm.created_at DESC LIMIT 50`;

        const [moments] = await db.query(query, params);

        if (moments.length > 0) {
            const momentIds = moments.map(m => m.id);
            const [reactions] = await db.query(
                `SELECT mr.moment_id, mr.user_id, mr.emoji, mr.created_at,
                        u.full_name as user_name, u.avatar_url
                 FROM moment_reactions mr
                 JOIN users u ON u.id = mr.user_id
                 WHERE mr.moment_id IN (?)
                 ORDER BY mr.created_at ASC`,
                [momentIds]
            );

            const reactionMap = {};
            reactions.forEach(r => {
                if (!reactionMap[r.moment_id]) {
                    reactionMap[r.moment_id] = [];
                }
                reactionMap[r.moment_id].push(r);
            });

            moments.forEach(m => {
                m.reactions = reactionMap[m.id] || [];
            });
        }

        return res.status(200).json({ success: true, data: moments });
    } catch (error) {
        console.error('GetFeedMoments error:', error);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    }
};

// Thả biểu cảm cảm xúc (React) vào khoảnh khắc Locket
exports.reactMoment = async (req, res) => {
    try {
        const userId = req.user.id;
        const { momentId, emoji } = req.body;

        if (!momentId || !emoji) {
            return res.status(400).json({ success: false, message: 'momentId and emoji are required.' });
        }

        await db.query(
            `INSERT INTO moment_reactions (moment_id, user_id, emoji)
             VALUES (?, ?, ?)
             ON DUPLICATE KEY UPDATE emoji = VALUES(emoji), created_at = CURRENT_TIMESTAMP`,
            [momentId, userId, emoji]
        );

        return res.status(200).json({ success: true, message: 'Reaction recorded successfully.' });
    } catch (error) {
        console.error('ReactMoment error:', error);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    }
};
