const express = require('express');
const cors = require('cors');
const path = require('node:path');
const db = require('./config/db');
const upload = require('./middlewares/upload.middleware');

function createApp({ database = db } = {}) {
    const app = express();
    app.disable('x-powered-by');
    app.use(cors());
    app.use(express.json({ limit: '1mb' }));
    app.use(express.urlencoded({ extended: false, limit: '1mb' }));
    app.use('/uploads',require('./media.routes'));
    app.get('/api/health', (req, res) => res.json({ status: 'OK', message: 'Orbit API is running.' }));
    app.get('/api/ready', async (req, res) => {
        try {
            await database.query('SELECT birth_date FROM users LIMIT 0');
            await database.query('SELECT last_read_message_id FROM conversation_members LIMIT 0');
            await database.query('SELECT client_message_id,edited_at,deleted_at FROM messages LIMIT 0');
            for (const table of ['push_devices', 'location_shares', 'meetups', 'meetup_responses','notification_jobs','spaces','space_members','space_posts','space_comments','user_notifications','space_documents','space_events','space_polls','space_tasks']) {
                await database.query(`SELECT 1 FROM ${table} LIMIT 0`);
            }
            res.json({ status: 'READY' });
        } catch (error) {
            const schema = ['ER_NO_SUCH_TABLE', 'ER_BAD_FIELD_ERROR', 'ER_BAD_DB_ERROR'].includes(error.code);
            res.status(503).json({ success: false, code: schema ? 'MIGRATION_REQUIRED' : 'DATABASE_UNAVAILABLE',
                message: schema ? 'Run npm run db:setup or npm run db:migrate.' : 'Database connection is unavailable.' });
        }
    });
    app.use('/api/auth', require('./routes/auth.routes'));
    app.use('/api/users', require('./routes/user.routes'));
    app.use('/api/chat', require('./routes/chat.routes'));
    app.use('/api/chat',require('./chat-management.routes'));
    app.use('/api/spaces',require('./spaces.routes'));
    app.use('/api/notifications',require('./notifications.routes'));
    app.use('/api/locket', require('./routes/locket.routes'));
    app.use('/api/location', require('./location.routes'));
    app.use('/api/meetups', require('./meetups.routes'));
    require('./push')(app);
    app.locals.dispatcher=require('./lib/outbox').createDispatcher({db:database,getIO:()=>app.get('io'),getPush:()=>app.locals});
    app.use((req, res) => res.status(404).json({ success: false, code: 'NOT_FOUND', message: 'Endpoint not found.' }));
    app.use((error, req, res, next) => {
        if (res.headersSent) return next(error);
        if ([401,403,404,409].includes(error.status)) return res.status(error.status).json({success:false,message:error.message});
        const large = error.code === 'LIMIT_FILE_SIZE' || error.type === 'entity.too.large';
        const bad = error.name === 'MulterError' || error.type === 'entity.parse.failed' || error.status === 400;
        if (!large && !bad) console.error('API error:', error.code || error.name);
        res.status(large ? 413 : bad ? 400 : 500).json({
            success: false,
            code: large ? 'PAYLOAD_TOO_LARGE' : bad ? 'INVALID_REQUEST' : 'INTERNAL_ERROR',
            message: large ? 'The uploaded content exceeds the size limit.'
                : bad ? 'Invalid request body or attachment field.' : 'Internal server error.'
        });
    });
    return app;
}
module.exports = { createApp };
