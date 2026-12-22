const db = require('../config/db');
const { notify } = require('../chat-notifications');
const {enqueue,wake}=require('../lib/outbox');

// Lấy danh sách cuộc trò chuyện của user
exports.getConversations = async (req, res) => {
    try {
        const userId = req.user.id;

        const [conversations] = await db.query(
            `SELECT c.id, c.type, c.title, c.avatar_url, c.updated_at,
                    (SELECT COUNT(*) FROM messages m WHERE m.conversation_id = c.id AND m.id > cm.last_read_message_id AND m.sender_id != cm.user_id) as unread_count,
                    (SELECT content FROM messages WHERE conversation_id = c.id ORDER BY id DESC LIMIT 1) as last_message,
                    (SELECT message_type FROM messages WHERE conversation_id = c.id ORDER BY id DESC LIMIT 1) as last_message_type,
                    (SELECT created_at FROM messages WHERE conversation_id = c.id ORDER BY id DESC LIMIT 1) as last_message_time,
                    -- Với chat 1-1, lấy tên và avatar của người đối diện
                    (CASE WHEN c.type = 'DIRECT' THEN
                        (SELECT u.full_name FROM conversation_members cm JOIN users u ON u.id = cm.user_id WHERE cm.conversation_id = c.id AND cm.user_id != ? LIMIT 1)
                     ELSE c.title END) as display_name,
                    (CASE WHEN c.type = 'DIRECT' THEN
                        (SELECT u.avatar_url FROM conversation_members cm JOIN users u ON u.id = cm.user_id WHERE cm.conversation_id = c.id AND cm.user_id != ? LIMIT 1)
                     ELSE c.avatar_url END) as display_avatar,
                    (CASE WHEN c.type = 'DIRECT' THEN
                        (SELECT u.phone_number FROM conversation_members cm JOIN users u ON u.id = cm.user_id WHERE cm.conversation_id = c.id AND cm.user_id != ? LIMIT 1)
                     ELSE NULL END) as target_phone,
                    (CASE WHEN c.type = 'DIRECT' THEN
                        (SELECT cm.user_id FROM conversation_members cm WHERE cm.conversation_id = c.id AND cm.user_id != ? LIMIT 1)
                     ELSE NULL END) as target_user_id
             FROM conversations c
             JOIN conversation_members cm ON cm.conversation_id = c.id
             WHERE cm.user_id = ?
             ORDER BY COALESCE(last_message_time, c.created_at) DESC`,
            [userId, userId, userId, userId, userId]
        );
        const [friends] = await db.query(
            `SELECT u.id, u.full_name, u.avatar_url, u.phone_number
             FROM friendships f JOIN users u ON u.id = f.friend_id
             WHERE f.user_id = ? AND f.status = 'ACCEPTED' ORDER BY u.full_name`, [userId]);
        const existing = new Set(conversations.filter(c => c.type === 'DIRECT').map(c => Number(c.target_user_id)));
        for (const friend of friends) {
            if (!existing.has(Number(friend.id))) conversations.push({
                id: -Number(friend.id), type: 'DIRECT', target_user_id: friend.id,
                display_name: friend.full_name, display_avatar: friend.avatar_url,
                target_phone: friend.phone_number, last_message: null,
                last_message_type: null, last_message_time: null, unread_count: 0
            });
        }
        return res.status(200).json({ success: true, data: conversations });
    } catch (error) {
        console.error('GetConversations error:', error);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    }
};

// Tạo hoặc lấy phòng chat 1-1
exports.getOrCreateDirectChat = async (req, res) => {
    const userId = req.user.id;
    const target = req.body?.targetUserId;
    if (!Number.isSafeInteger(target) || target <= 0 || target === userId) {
        return res.status(400).json({ success: false, message: 'Invalid target user ID.' });
    }
    let connection, locked = false, transaction = false;
    const pair = 'orbit_direct_' + [userId, target].sort((a, b) => a - b).join('_');
    try {
        connection = await db.getConnection();
        const [[lock]] = await connection.query('SELECT GET_LOCK(?, 5) AS acquired', [pair]);
        locked = Number(lock.acquired) === 1;
        if (!locked) return res.status(503).json({ success: false, message: 'Conversation is busy. Try again.' });
        await connection.beginTransaction(); transaction = true;
        const [users] = await connection.query('SELECT id FROM users WHERE id IN (?, ?)', [userId, target]);
        if (users.length !== 2) {
            await connection.rollback(); transaction = false;
            return res.status(404).json({ success: false, message: 'User not found.' });
        }
        const [existing] = await connection.query(
            `SELECT c.id FROM conversations c
             JOIN conversation_members cm1 ON cm1.conversation_id=c.id AND cm1.user_id=?
             JOIN conversation_members cm2 ON cm2.conversation_id=c.id AND cm2.user_id=?
             WHERE c.type = 'DIRECT' ORDER BY c.id LIMIT 1`, [userId, target]);
        if (existing.length) {
            await connection.commit(); transaction = false;
            return res.json({ success: true, data: { conversationId: existing[0].id } });
        }
        const [result] = await connection.query("INSERT INTO conversations (type) VALUES ('DIRECT')");
        await connection.query(
            'INSERT INTO conversation_members (conversation_id, user_id, role) VALUES (?, ?, ?), (?, ?, ?)',
            [result.insertId, userId, 'MEMBER', result.insertId, target, 'MEMBER']);
        await enqueue(connection,'conversation',result.insertId,'conversation_created:'+result.insertId,{members:[userId,target]});
        await connection.commit(); transaction = false;
        wake(req);
        return res.status(201).json({ success: true, data: { conversationId: result.insertId } });
    } catch (error) {
        if (transaction) await connection.rollback().catch(() => {});
        console.error('Create direct chat:', error.code || error.name);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    } finally {
        if (locked) await connection.query('SELECT RELEASE_LOCK(?)', [pair]).catch(() => {});
        if (connection) connection.release();
    }
};

// Tạo phòng chat nhóm
exports.createGroupChat = async (req, res) => {
    let connection;
    try {
        const userId = req.user.id;
        const { title, memberIds } = req.body || {};

        if (typeof title !== 'string' || !title.trim() || title.trim().length > 100 ||
            !Array.isArray(memberIds) || memberIds.length === 0 ||
            memberIds.some(id => !Number.isInteger(id) || id <= 0)) {
            return res.status(400).json({ success: false, message: 'Group title and members are required.' });
        }

        const members = [...new Set(memberIds)].filter(id => id !== userId);
        if (members.length < 2 || members.length > 100) {
            return res.status(400).json({ success: false, message: 'Select 2 to 100 friends.' });
        }
        connection = await db.getConnection();
        await connection.beginTransaction();
        const [friends] = await connection.query(
            "SELECT friend_id FROM friendships WHERE user_id = ? AND status = 'ACCEPTED' AND friend_id IN (?)", [userId, members]);
        if (friends.length !== members.length) {
            await connection.rollback();
            return res.status(400).json({ success: false, message: 'All members must be friends.' });
        }

        const [result] = await connection.query(
            "INSERT INTO conversations (type, title) VALUES ('GROUP', ?)",
            [title.trim()]
        );
        const convId = result.insertId;

        // Thêm người tạo làm ADMIN
        await connection.query(
            'INSERT INTO conversation_members (conversation_id, user_id, role) VALUES (?, ?, ?)',
            [convId, userId, 'ADMIN']
        );

        // Thêm các thành viên
        for (const mid of members) {
            if (mid !== userId) {
                await connection.query(
                    'INSERT IGNORE INTO conversation_members (conversation_id, user_id, role) VALUES (?, ?, ?)',
                    [convId, mid, 'MEMBER']
                );
            }
        }

        await enqueue(connection,'conversation',convId,'conversation_created:'+convId,{members:[userId,...members]});
        await connection.commit();
        wake(req);

        return res.status(201).json({ success: true, data: { conversationId: convId, title } });
    } catch (error) {
        if (connection) await connection.rollback().catch(() => {});
        console.error('CreateGroupChat error:', error);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    } finally { if (connection) connection.release(); }
};

// Lấy tin nhắn trong cuộc trò chuyện
exports.getMessages = async (req, res) => {
    const conversationId = Number(req.params.conversationId);
    const { afterId, limit } = req.query || {};
    const after = afterId === undefined ? 0 : Number(afterId);
    const pageSize = limit === undefined ? null : Number(limit);
    if (!Number.isSafeInteger(conversationId) || conversationId <= 0 ||
        !Number.isSafeInteger(after) || after < 0 ||
        (pageSize !== null && (!Number.isSafeInteger(pageSize) || pageSize < 1 || pageSize > 100))) {
        return res.status(400).json({ success: false, message: 'Invalid conversation or pagination.' });
    }
    try {
        const [members] = await db.query('SELECT 1 FROM conversation_members WHERE conversation_id = ? AND user_id = ?',
            [conversationId, req.user.id]);
        if (!members.length) return res.status(403).json({ success: false, message: 'Not a conversation member.' });
        const params = [conversationId, after];
        if (pageSize !== null) params.push(pageSize + 1);
        const [rows] = await db.query(
            `SELECT m.id, m.conversation_id, m.sender_id, m.message_type, m.content,
                    m.file_url, m.file_name, m.file_size, m.created_at,m.edited_at,m.deleted_at,
                    u.full_name AS sender_name, u.avatar_url AS sender_avatar
             FROM messages m JOIN users u ON u.id=m.sender_id
             WHERE m.conversation_id=? AND m.id>? ORDER BY m.id ASC${pageSize === null ? '' : ' LIMIT ?'}`, params);
        const data = pageSize === null ? rows : rows.slice(0, pageSize);
        const page = pageSize === null ? {} : {
            hasMore: rows.length > pageSize, nextAfterId: data.length ? data[data.length - 1].id : after
        };
        return res.json({ success: true, data, ...page });
    } catch (error) {
        console.error('Get messages:', error.code || error.name);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    }
};

// Gửi tin nhắn (Text, Image, Video, Audio, File)
exports.sendMessage = async (req, res) => {
    let connection, transaction = false, keepUpload = false;
    const { conversationId: rawId, content, messageType = 'TEXT', clientMessageId, fileUrl, fileName } = req.body || {};
    const conversationId = Number(rawId);
    const userId = req.user.id;
    async function replay() {
        const [rows] = await db.query('SELECT m.*, u.full_name AS sender_name, u.avatar_url AS sender_avatar FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.sender_id=? AND m.client_message_id=?',
            [userId, clientMessageId]);
        if (!rows.length) throw new Error('Duplicate message could not be loaded');
        if (Number(rows[0].conversation_id) !== conversationId) {
            return res.status(409).json({ success: false, message: 'Client message ID belongs to another conversation.' });
        }
        return res.json({ success: true, data: rows[0] });
    }
    try {
        if (!Number.isSafeInteger(conversationId) || conversationId <= 0 ||
            !['TEXT', 'IMAGE', 'VIDEO', 'AUDIO', 'FILE', 'MOMENT'].includes(messageType) ||
            (clientMessageId !== undefined && (typeof clientMessageId !== 'string' ||
                !/^[0-9a-f]{8}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{4}-[0-9a-f]{12}$/i.test(clientMessageId))) ||
            (content !== undefined && content !== null && (typeof content !== 'string' || Buffer.byteLength(content, 'utf8') > 65535)) ||
            (messageType === 'TEXT' && (typeof content !== 'string' || !content.trim())) ||
            (['IMAGE', 'VIDEO', 'AUDIO', 'FILE'].includes(messageType) && !req.file) ||
            (req.file && ['IMAGE', 'VIDEO', 'AUDIO'].includes(messageType) &&
                !req.file.mimetype.startsWith(messageType.toLowerCase() + '/')) ||
            (fileName != null && (typeof fileName !== 'string' || fileName.length > 255)) ||
            (req.file && (req.file.originalname.length > 255 || messageType==='MOMENT')) ||
            (fileUrl != null && (typeof fileUrl !== 'string' || fileUrl.length > 255))) {
            return res.status(400).json({ success: false, message: 'Invalid message content or attachment.' });
        }
        connection = await db.getConnection();
        await connection.beginTransaction(); transaction = true;
        await connection.query('SELECT id FROM conversations WHERE id=? FOR UPDATE',[conversationId]);
        const [membership] = await connection.query(
            'SELECT 1 FROM conversation_members WHERE conversation_id = ? AND user_id = ?', [conversationId, userId]);
        if (!membership.length) {
            await connection.rollback(); transaction = false;
            return res.status(403).json({ success: false, message: 'Not a conversation member.' });
        }
        if (messageType==='MOMENT' && fileUrl && !req.file) {
            const [photos]=await connection.query(
                `SELECT 1 FROM locket_moments lm WHERE lm.image_url=? AND (lm.sender_id=? OR EXISTS(SELECT 1 FROM friendships f WHERE f.user_id=? AND f.friend_id=lm.sender_id AND f.status='ACCEPTED'))
                 UNION ALL SELECT 1 FROM meetups m JOIN conversation_members cm ON cm.conversation_id=m.conversation_id WHERE CONCAT('/api/meetups/',m.id,'/image')=? AND cm.user_id=? LIMIT 1`,
                [fileUrl,userId,userId,fileUrl,userId]);
            if(!photos.length){await connection.rollback();transaction=false;return res.status(403).json({success:false,message:'Image is not available to this account.'});}
        }
        let result;
        try {
            [result] = await connection.query(
                `INSERT INTO messages (conversation_id, sender_id, message_type, content, file_url, file_name, file_size, client_message_id)
                 VALUES (?, ?, ?, ?, ?, ?, ?, ?)`,
                [conversationId, userId, messageType, content || null,
                    req.file ? '/uploads/' + req.file.filename : fileUrl || null,
                    req.file ? req.file.originalname : fileName || null,
                    req.file ? req.file.size : null, clientMessageId || null]);
        } catch (error) {
            if (error.code !== 'ER_DUP_ENTRY' || !clientMessageId) throw error;
            await connection.rollback(); transaction = false;
            connection.release(); connection = null;
            return await replay(); // Unique key handles concurrent retries; no second broadcast/push.
        }
        const [messages] = await connection.query(
            'SELECT m.*, u.full_name AS sender_name, u.avatar_url AS sender_avatar FROM messages m JOIN users u ON u.id=m.sender_id WHERE m.id=?',
            [result.insertId]);
        await connection.query('UPDATE conversations SET updated_at=NOW() WHERE id=?', [conversationId]);
        const [members] = await connection.query('SELECT user_id FROM conversation_members WHERE conversation_id=?', [conversationId]);
        await enqueue(connection,'chat',result.insertId,'chat:'+result.insertId);
        keepUpload = !!req.file;
        await connection.commit(); transaction = false;
        wake(req);
        return res.status(201).json({ success: true, data: messages[0] });
    } catch (error) {
        if (transaction) await connection.rollback().catch(() => {});
        console.error('Send message:', error.code || error.name);
        return res.status(500).json({ success: false, message: 'Internal server error.' });
    } finally {
        if (connection) connection.release();
        if (req.file && !keepUpload) {
            await require('node:fs/promises').unlink(req.file.path).catch(() => {});
        }
    }
};

exports.markRead = async (req, res) => {
    try {
        const conversationId = Number(req.params.conversationId);
        const messageId = Number(req.body?.messageId);
        if (!Number.isSafeInteger(conversationId) || conversationId <= 0 || !Number.isSafeInteger(messageId) || messageId <= 0) return res.status(400).json({ success: false });
        const [result] = await db.query(
            'UPDATE conversation_members SET last_read_message_id = GREATEST(last_read_message_id, ?) WHERE conversation_id = ? AND user_id = ? AND EXISTS (SELECT 1 FROM messages WHERE id = ? AND conversation_id = ?)',
            [messageId, conversationId, req.user.id, messageId, conversationId]);
        if (!result.affectedRows) return res.status(403).json({ success: false });
        notify(req, [req.user.id]);
        res.json({ success: true });
    } catch (error) {
        console.error('MarkRead error:', error);
        res.status(500).json({ success: false });
    }
};
