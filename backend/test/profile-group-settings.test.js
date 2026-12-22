const { test } = require('node:test');
const assert = require('node:assert/strict');
const vm = require('node:vm');
const fs = require('node:fs');
const path = require('node:path');

function controller(name, db) {
    const context = { exports: {}, require: () => db, console, Date };
    vm.runInNewContext(fs.readFileSync(path.join(__dirname, '../src/controllers/' + name + '.js'), 'utf8'), context);
    return context.exports;
}
function response() {
    return { code: 200, status(code) { this.code = code; return this; }, json(body) { this.body = body; return this; } };
}

test('profile saves validated personal details for the authenticated user', async () => {
    let args;
    const api = controller('user.controller', { query: async (...values) => { args = values; } });
    const res = response();
    await api.updateProfile({ user: { id: 4 }, body: {
        fullName: ' An ', phoneNumber: '0912345678', birthDate: '1999-04-12', bio: 'Hello'
    } }, res);
    assert.equal(res.code, 200);
    assert.deepEqual(Array.from(args[1]), ['An', '0912345678', '1999-04-12', 'Hello', 4]);
});

test('invalid calendar date is rejected before writing', async () => {
    const api = controller('user.controller', { query: async () => { throw Error('unexpected query'); } });
    const res = response();
    await api.updateProfile({ user: { id: 4 }, body: { birthDate: '2000-02-31' } }, res);
    assert.equal(res.code, 400);
});

test('only group admins may rename or add members', async () => {
    let rolledBack = false;
    const api = controller('group-settings.controller', { getConnection: async () => ({
        beginTransaction: async () => {},
        query: async sql => sql.includes('FOR UPDATE') ? [[{ id: 7 }]] : [[{ role: 'MEMBER' }]],
        rollback: async () => { rolledBack = true; }, release() {}
    }) });
    const res = response();
    await api.rename({ params: { conversationId: '7' }, user: { id: 2 }, body: { title: 'New' } }, res);
    assert.equal(res.code, 403); assert.ok(rolledBack);
});

test('admin can add an accepted friend and not an existing member', async () => {
    let inserted = false, committed = false;
    const api = controller('group-settings.controller', { getConnection: async () => ({
        beginTransaction: async () => {},
        query: async sql => {
            if (sql.includes('FOR UPDATE')) return [[{ id: 7 }]];
            if (sql.includes('SELECT role')) return [[{ role: 'ADMIN' }]];
            if (sql.includes('FROM friendships')) return [[{ friend_id: 3 }]];
            if (sql.includes('AND user_id')) return [[]];
            if (sql.includes('INSERT INTO')) { inserted = true; return [{}]; }
            return [[{ user_id: 1 }, { user_id: 3 }]];
        },
        commit: async () => { committed = true; }, release() {}
    }) });
    const res = response();
    await api.addMember({ params: { conversationId: '7' }, user: { id: 1 }, body: { memberId: 3 },
        app: { get: () => null } }, res);
    assert.equal(res.code, 200); assert.ok(inserted); assert.ok(committed);
});
