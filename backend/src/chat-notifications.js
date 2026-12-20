// Delivery failures must never turn an already persisted message into HTTP 500.
function notify(req, memberIds, message) {
    try {
        const io = req.app?.get('io');
        if (io) for (const id of memberIds) {
            if (message) io.to(`user_${id}`).emit('new_message', message);
            io.to(`user_${id}`).emit('conversation_changed');
        }
    } catch (error) { console.warn('Chat realtime:', error.code || error.name); }
    const push = req.app?.locals?.pushChat;
    if (message && push) {
        const recipients = memberIds.filter(id => Number(id) !== Number(message.sender_id));
        Promise.resolve().then(() => push(recipients, message))
            .catch(error => console.warn('Chat push:', error.code || error.name));
    }
}
module.exports = { notify };
