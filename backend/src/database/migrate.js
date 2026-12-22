const fs = require('node:fs/promises');
const path = require('node:path');

async function statements(connection, sql) {
    const clean = sql.replace(/^\s*--.*$/gm, '');
    for (const statement of clean.split(';').map(s => s.trim()).filter(Boolean)) {
        await connection.query(statement);
    }
}
async function hasColumn(connection, table, column) {
    const [rows] = await connection.query(
        'SELECT 1 FROM information_schema.COLUMNS WHERE TABLE_SCHEMA=DATABASE() AND TABLE_NAME=? AND COLUMN_NAME=?', [table, column]);
    return rows.length > 0;
}
async function migrate(connection, { initialize = false, log = console.log } = {}) {
    const [[lock]] = await connection.query("SELECT GET_LOCK(CONCAT('orbit_schema_',LEFT(DATABASE(),48)),10) AS acquired");
    if (Number(lock.acquired) !== 1) throw new Error('Another migration is running; try again later.');
    try {
        if (initialize) {
            let base = await fs.readFile(path.join(__dirname, '../../database/schema.sql'), 'utf8');
            base = base.split('-- SEED DATA')[0].replace(/^CREATE DATABASE.*$/gm, '').replace(/^USE .*$/gm, '');
            await statements(connection, base);
        }
        if (!await hasColumn(connection, 'users', 'id')) throw new Error('Core tables are missing. Run npm run db:setup first.');
        await connection.query('CREATE TABLE IF NOT EXISTS schema_migrations (name VARCHAR(255) PRIMARY KEY, applied_at TIMESTAMP DEFAULT CURRENT_TIMESTAMP)');
        const [done] = await connection.query('SELECT name FROM schema_migrations');
        const applied = new Set(done.map(row => row.name));
        const directory = path.join(__dirname, '../../database/migrations');
        for (const file of (await fs.readdir(directory)).filter(file => /^\d+_.*\.sql$/.test(file)).sort()) {
            if (applied.has(file)) continue;
            if (file === '005_profile_birth_date.sql') {
                if(!await hasColumn(connection,'users','birth_date')) await connection.query('ALTER TABLE users ADD COLUMN birth_date DATE NULL');
            } else if (file === '005_delivery_and_messages.sql') {
                for (const column of ['edited_at','deleted_at']) {
                    if (!await hasColumn(connection,'messages',column)) await connection.query('ALTER TABLE messages ADD COLUMN '+column+' DATETIME(3) NULL');
                }
                const sql=await fs.readFile(path.join(directory,file),'utf8');
                await statements(connection,sql.replace(/^ALTER TABLE.*$/gm,''));
            } else if (file === '001_chat_read_state.sql') {
                // Fresh schema and manually upgraded databases may already contain part/all of 001.
                if (!await hasColumn(connection, 'conversation_members', 'last_read_message_id')) {
                    await connection.query('ALTER TABLE conversation_members ADD COLUMN last_read_message_id INT NOT NULL DEFAULT 0');
                }
                if (!await hasColumn(connection, 'messages', 'client_message_id')) {
                    await connection.query('ALTER TABLE messages ADD COLUMN client_message_id VARCHAR(36) NULL');
                }
                const [indexes] = await connection.query("SHOW INDEX FROM messages WHERE Key_name='uq_message_client'");
                if (!indexes.length) await connection.query('ALTER TABLE messages ADD UNIQUE KEY uq_message_client (sender_id, client_message_id)');
            } else {
                await statements(connection, await fs.readFile(path.join(directory, file), 'utf8'));
            }
            await connection.query('INSERT INTO schema_migrations (name) VALUES (?)', [file]);
            log('Applied ' + file);
        }
    } finally {
        await connection.query("SELECT RELEASE_LOCK(CONCAT('orbit_schema_',LEFT(DATABASE(),48)))");
    }
}
module.exports = { migrate, statements };
