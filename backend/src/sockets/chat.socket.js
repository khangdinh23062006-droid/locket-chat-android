const jwt = require('jsonwebtoken');
module.exports = (io, options = {}) => {
    io.use((socket, next) => {
        try {
            const user = jwt.verify(socket.handshake.auth.token, process.env.JWT_SECRET || 'locket_chat_super_secret_jwt_key_2026');
            if (!Number.isSafeInteger(user.id) || user.id <= 0) return next(new Error('Invalid account'));
            socket.userId = user.id;
            next();
        } catch (error) { next(new Error('Authentication required')); }
    });
    io.on('connection', socket => socket.join(`user_${socket.userId}`));
    require('./call.socket')(io, options);
    // Only the REST controller broadcasts messages after persistence.
};
