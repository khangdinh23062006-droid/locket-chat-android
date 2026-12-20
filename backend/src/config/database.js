const path = require('node:path');
require('dotenv').config({ path: path.join(__dirname, '../../.env') });

function databaseConfig() {
    return {
        host: process.env.DB_HOST || '127.0.0.1',
        user: process.env.DB_USER || 'root',
        password: process.env.DB_PASSWORD || '',
        database: process.env.DB_NAME || 'locket_chat_db',
        port: Number(process.env.DB_PORT || 3306),
        charset: 'utf8mb4',
        connectTimeout: 5000
    };
}
module.exports = { databaseConfig };
