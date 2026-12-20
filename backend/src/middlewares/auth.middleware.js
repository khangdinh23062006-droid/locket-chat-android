const jwt = require('jsonwebtoken');

module.exports = (req, res, next) => {
    const header = req.headers.authorization;
    if (typeof header !== 'string' || !header.trim()) {
        return res.status(401).json({ success: false, message: 'Access denied. No token provided.' });
    }
    const token = header.startsWith('Bearer ') ? header.slice(7) : header;
    try {
        const user = jwt.verify(token, process.env.JWT_SECRET || 'locket_chat_super_secret_jwt_key_2026');
        if (!user || !Number.isSafeInteger(user.id) || user.id <= 0) throw new Error('Invalid account');
        req.user = user;
        next();
    } catch (error) {
        res.status(403).json({ success: false, message: 'Invalid or expired token.' });
    }
};
