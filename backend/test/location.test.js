const {test} = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const express = require('express');

test('location sharing checks membership, ownership, expiry and coordinates', async t => {
    const calls = [];
    const db = {query: async (sql, params) => {
        calls.push({sql, params});
        return sql.startsWith('SELECT 1') ? [[]] : [{affectedRows: 0}];
    }};
    const sandbox = {module: {exports: {}}, console, require: name =>
        name === './config/db' ? db :
        name === './middlewares/auth.middleware' ? (req, res, next) => {req.user = {id: 5}; next();} : require(name)};
    vm.runInNewContext(fs.readFileSync(require.resolve('../src/location.routes'), 'utf8'), sandbox);
    const app = express();
    app.use(express.json());
    app.use('/location', sandbox.module.exports);
    const server = app.listen(0, '127.0.0.1');
    t.after(() => server.close());
    await new Promise(resolve => server.once('listening', resolve));
    const base = 'http://127.0.0.1:' + server.address().port + '/location';
    const request = (url, method, body) => fetch(base + url, {method, headers:{'Content-Type':'application/json'}, body:body && JSON.stringify(body)});
    assert.equal((await request('/conversations/4', 'POST', {latitude:91, longitude:1})).status, 400);
    assert.equal(calls.length, 0);
    assert.equal((await request('/conversations/4', 'POST', {latitude:10, longitude:106})).status, 404);
    assert.match(calls.at(-1).sql, /FROM conversation_members/);
    assert.deepEqual(Array.from(calls.at(-1).params), [10,106,4,5]);
    assert.equal((await request('/conversations/4', 'GET')).status, 404);
    assert.equal((await request('/9', 'PUT', {latitude:10, longitude:106})).status, 404);
    assert.match(calls.at(-1).sql, /s.owner_id=\?/);
    assert.match(calls.at(-1).sql, /s.expires_at>UTC_TIMESTAMP/);
    assert.equal((await request('/9', 'DELETE')).status, 404);
    assert.match(calls.at(-1).sql, /owner_id=\?/);
});
