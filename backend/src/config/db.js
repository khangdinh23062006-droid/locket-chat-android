const mysql = require('mysql2/promise');
const { databaseConfig } = require('./database');

module.exports = mysql.createPool({
    ...databaseConfig(),
    waitForConnections: true,
    connectionLimit: 10,
    queueLimit: 0
});
