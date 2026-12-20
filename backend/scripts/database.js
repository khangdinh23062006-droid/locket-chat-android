const mysql = require('mysql2/promise');
const { databaseConfig } = require('../src/config/database');
const { migrate } = require('../src/database/migrate');

async function main() {
    const initialize = process.argv.includes('--setup');
    const config = databaseConfig();
    let connection;
    try {
        connection = await mysql.createConnection({ ...config, database: initialize ? undefined : config.database });
        if (initialize) {
            await connection.query('CREATE DATABASE IF NOT EXISTS ?? CHARACTER SET utf8mb4 COLLATE utf8mb4_unicode_ci', [config.database]);
            await connection.query('USE ??', [config.database]);
        }
        await migrate(connection, { initialize });
        console.log('Database schema is up to date. Existing data has been preserved.');
    } catch (error) {
        console.error('Database setup failed:', error.code || error.message);
        console.error('Check backend/.env and MySQL permissions; no database was dropped.');
        process.exitCode = 1;
    } finally { if (connection) await connection.end(); }
}
main();
