const {test}=require('node:test'),assert=require('node:assert/strict');
const {cutoff}=require('../src/moment-retention');
test('month rollover follows Vietnam timezone including new year',()=>{
 assert.equal(cutoff(new Date('2026-12-31T16:59:59Z')),'2026-12-01 00:00:00');
 assert.equal(cutoff(new Date('2026-12-31T17:00:00Z')),'2027-01-01 00:00:00');
});
test('leap February ends at the correct Vietnam month boundary',()=>{
 assert.equal(cutoff(new Date('2028-02-29T16:59:59Z')),'2028-02-01 00:00:00');
 assert.equal(cutoff(new Date('2028-02-29T17:00:00Z')),'2028-03-01 00:00:00');
});
